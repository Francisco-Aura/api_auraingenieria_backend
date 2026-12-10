package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.CambioEstadoRequest;
import api.aura.dto.modulo_tareas.TareaDTO;
import api.aura.dto.modulo_tareas.TiempoDTO;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaEstado;
import api.aura.entity.modulo_tareas.mt_TareaTramo;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_TareaEstadoRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Control de tiempo por tarea. Un usuario solo tiene un tramo corriendo a la vez: empezar otra tarea cierra la anterior en la
 * misma transacción. No toca el contador {@code duracionActivaSegundos} de la tarea.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TareaTiempoService {

    /** Un tramo abierto más de estas horas se da por olvidado y se cierra al llegar a ellas. */
    static final long MAX_HORAS_TRAMO = 12;

    /** Rango máximo que admite el resumen. */
    static final long MAX_DIAS_RESUMEN = 366;

    private final mt_TareaTramoRepository tramoRepository;
    private final mt_TareaRepository tareaRepository;
    private final mt_TareaEstadoRepository estadoRepository;
    private final UsuarioRepository usuarioRepository;
    private final TareaService tareaService;

    /** Tipo de trabajo de las subcategorías. Opcional: sin él, ninguna tarea se trata como actividad. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TiposSubcategoria tiposSubcategoria;

    /** Empieza a contar en la tarea, parando la que corriera. Si ya corre en esa misma tarea no hace nada. */
    @Transactional
    public TiempoDTO.Estado iniciar(Long tareaId, Integer usuarioId) {
        return iniciar(tareaId, usuarioId, null);
    }

    /**
     * Como {@link #iniciar(Long, Integer)}, pero el tramo empieza en {@code instante} (el widget de escritorio envía lo que
     * hizo sin conexión). Se ajusta a [fin del último tramo, ahora] y a un máximo de 24 h atrás.
     */
    @Transactional
    public TiempoDTO.Estado iniciar(Long tareaId, Integer usuarioId, Instant instante) {
        LocalDateTime ahora = LocalDateTime.now();
        LocalDateTime momento = momento(usuarioId, instante, ahora);
        tareaRepository.bloquear(tareaId);
        mt_Tarea tarea = tareaRepository.findById(tareaId)
                .orElseThrow(() -> new IllegalArgumentException("Tarea no encontrada"));
        if (!puedeTrabajar(tarea, usuarioId)) {
            throw new SecurityException("Solo se puede controlar el tiempo de las tareas asignadas a uno mismo");
        }
        if (tarea.getEstado() != null && Boolean.TRUE.equals(tarea.getEstado().getEstadoFinal())) {
            throw new IllegalStateException("La tarea ya está completada");
        }

        Optional<mt_TareaTramo> abierto = tramoRepository.buscarAbiertoBloqueando(usuarioId);
        if (abierto.isPresent()) {
            mt_TareaTramo actual = abierto.get();
            if (!terminado(actual, ahora) && actual.getTarea().getId().equals(tareaId)) {
                return estado(usuarioId, ahora);
            }
            LocalDateTime corte = momento.isBefore(actual.getInicio()) ? actual.getInicio() : momento;
            momento = corte;
            cerrar(actual, corte, mt_TareaTramo.CIERRE_CAMBIO_TAREA);
            tramoRepository.flush();
        }

        // Trabajar en una tarea la pone en curso (la misma regla que «Reanudar»). La copia de una tarea del Planificador no: su estado
        // lo decide el Planificador. Una compartida tampoco: la usan varias personas a la vez y su estado no es de ninguna
        if (tarea.getTareaProyectoId() == null && !tareaService.esCompartida(tarea) && (tarea.getEstado() == null || !Boolean.TRUE.equals(tarea.getEstado().getCuentaTiempo()))) {
            mt_TareaEstado enCurso = estadoRepository.findByCuentaTiempoTrueAndEstadoFinalFalseOrderByOrdenAsc().stream()
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("No hay un estado «en progreso» configurado"));
            CambioEstadoRequest cambio = new CambioEstadoRequest();
            cambio.setEstadoId(enCurso.getId());
            cambio.setUsuarioAccionId(usuarioId);
            tareaService.cambiarEstado(tareaId, cambio);
        }

        tramoRepository.save(mt_TareaTramo.builder()
                .tarea(tarea)
                .usuario(usuarioRepository.getReferenceById(usuarioId))
                .inicio(momento)
                .build());
        tramoRepository.flush();
        return estado(usuarioId, ahora);
    }

    /** Para el cronómetro. Sin nada corriendo no hace nada. */
    @Transactional
    public TiempoDTO.Estado pausar(Integer usuarioId) {
        return pausar(usuarioId, 0);
    }

    /**
     * Para el cronómetro por inactividad: el tramo termina {@code inactivoSegundos} antes de ahora (cuando el usuario dejó
     * de trabajar), sin pasar de su inicio. Con 0 es una pausa normal.
     */
    @Transactional
    public TiempoDTO.Estado pausar(Integer usuarioId, long inactivoSegundos) {
        return pausar(usuarioId, inactivoSegundos, null);
    }

    /** Como {@link #pausar(Integer, long)}, con la pausa hecha en {@code instante} (sin conexión); mismos límites que al iniciar. */
    @Transactional
    public TiempoDTO.Estado pausar(Integer usuarioId, long inactivoSegundos, Instant instante) {
        LocalDateTime ahora = LocalDateTime.now();
        LocalDateTime ref = momento(usuarioId, instante, ahora);
        long inactivo = Math.max(0, inactivoSegundos);
        tramoRepository.buscarAbiertoBloqueando(usuarioId).ifPresent(t -> {
            LocalDateTime base = ref.isBefore(t.getInicio()) ? t.getInicio() : ref;
            if (inactivo == 0) {
                cerrar(t, base, mt_TareaTramo.CIERRE_MANUAL);
                return;
            }
            LocalDateTime fin = base.minusSeconds(inactivo);
            if (fin.isBefore(t.getInicio())) {
                fin = t.getInicio();
            }
            if (terminado(t, fin)) {
                cerrarPorOlvido(t, ahora);
            } else {
                t.setFin(fin);
                t.setCierre(mt_TareaTramo.CIERRE_INACTIVIDAD);
                tramoRepository.save(t);
            }
        });
        tramoRepository.flush();
        return estado(usuarioId, ahora);
    }

    /**
     * Respuesta del usuario al volver de una inactividad ya pausada. TRABAJANDO suma el tiempo inactivo al mismo tramo y BANO
     * lo deja fuera. LLAMADA lo suma, pero a otra tarea: una existente suya ({@code tareaId}) o una nueva que se crea con
     * {@code tituloNueva}. Todo vale solo sobre el último tramo cerrado por inactividad y mientras no haya otro corriendo.
     */
    @Transactional
    public TiempoDTO.Estado resolverInactividad(Integer usuarioId, String motivo, Long tareaId, String tituloNueva) {
        String m = motivo == null ? "" : motivo.trim().toUpperCase();
        if (!m.equals("TRABAJANDO") && !m.equals("LLAMADA") && !m.equals("BANO")) {
            throw new IllegalArgumentException("Motivo no válido: use TRABAJANDO, LLAMADA o BANO");
        }
        boolean hayNueva = tituloNueva != null && !tituloNueva.isBlank();
        if (m.equals("LLAMADA") && tareaId == null && !hayNueva) {
            throw new IllegalArgumentException("Una llamada debe asignarse a una tarea existente o a una nueva");
        }
        LocalDateTime ahora = LocalDateTime.now();
        if (tramoRepository.buscarAbiertoBloqueando(usuarioId).isPresent()) {
            throw new IllegalStateException("Ya hay una tarea corriendo: no hay inactividad que resolver");
        }
        List<mt_TareaTramo> ultimos = tramoRepository.ultimosCerrados(usuarioId, PageRequest.of(0, 1));
        if (ultimos.isEmpty() || !mt_TareaTramo.CIERRE_INACTIVIDAD.equals(ultimos.get(0).getCierre())) {
            throw new IllegalStateException("No hay ninguna inactividad pendiente de resolver");
        }
        mt_TareaTramo t = ultimos.get(0);
        if (m.equals("BANO")) {
            t.setCierre(mt_TareaTramo.CIERRE_INACT_BANO);
        } else if (m.equals("TRABAJANDO")) {
            LocalDateTime nuevoFin = min(ahora, limiteCierre(t));
            if (nuevoFin.isAfter(t.getFin())) {
                t.setFin(nuevoFin);
            }
            t.setCierre(mt_TareaTramo.CIERRE_INACT_TRABAJO);
        } else {
            mt_Tarea destino = hayNueva ? crearTareaDeLlamada(usuarioId, tituloNueva.trim()) : tareaDeLlamada(tareaId, usuarioId);
            LocalDateTime desde = t.getFin();
            LocalDateTime hasta = min(ahora, desde.plusHours(MAX_HORAS_TRAMO));
            t.setCierre(mt_TareaTramo.CIERRE_INACT_LLAMADA);
            if (hasta.isAfter(desde)) {
                tramoRepository.save(mt_TareaTramo.builder()
                        .tarea(destino)
                        .usuario(usuarioRepository.getReferenceById(usuarioId))
                        .inicio(desde)
                        .fin(hasta)
                        .cierre(mt_TareaTramo.CIERRE_INACT_LLAMADA)
                        .build());
            }
        }
        tramoRepository.saveAndFlush(t);
        return estado(usuarioId, ahora);
    }

    private mt_Tarea tareaDeLlamada(Long tareaId, Integer usuarioId) {
        mt_Tarea tarea = tareaRepository.findById(tareaId)
                .orElseThrow(() -> new IllegalArgumentException("Tarea no encontrada"));
        if (!puedeTrabajar(tarea, usuarioId)) {
            throw new SecurityException("Solo se puede asignar tiempo a las tareas asignadas a uno mismo");
        }
        if (completada(tarea)) {
            throw new IllegalStateException("La tarea ya está completada");
        }
        return tarea;
    }

    /** Crea la tarea de la llamada, asignada a quien la hizo. */
    private mt_Tarea crearTareaDeLlamada(Integer usuarioId, String titulo) {
        TareaDTO dto = new TareaDTO();
        dto.setTitulo(titulo);
        dto.setUsuarioAsignadoId(usuarioId);
        dto.setUsuarioCreadorId(usuarioId);
        dto.setUsuarioAccionId(usuarioId);
        TareaDTO creada = tareaService.crear(dto);
        return tareaRepository.findById(creada.getId())
                .orElseThrow(() -> new IllegalStateException("No se pudo crear la tarea"));
    }

    /** Vuelve a la última tarea con la que se trabajó. Si ya hay una corriendo no hace nada. */
    @Transactional
    public TiempoDTO.Estado reanudar(Integer usuarioId) {
        TiempoDTO.Estado actual = estado(usuarioId, LocalDateTime.now());
        if (actual.isActivo()) {
            return actual;
        }
        if (actual.getUltimaTareaId() == null) {
            throw new IllegalStateException("No hay ninguna tarea anterior que reanudar");
        }
        return iniciar(actual.getUltimaTareaId(), usuarioId);
    }

    /**
     * Vuelve a lo que se estaba haciendo antes de la tarea de ahora (la que corre o, si no corre ninguna, la última). Pensado para
     * después de una llamada: se salta las actividades y vuelve a la última tarea normal. Si la de ahora no es una actividad, vuelve
     * a la tarea distinta anterior. Solo mira lo trabajado en las últimas {@link #MAX_HORAS_TRAMO} horas.
     */
    @Transactional
    public TiempoDTO.Estado volver(Integer usuarioId) {
        return volver(usuarioId, null);
    }

    /** Como {@link #volver(Integer)}, con la vuelta hecha en {@code instante} (sin conexión); mismos límites que al iniciar. */
    @Transactional
    public TiempoDTO.Estado volver(Integer usuarioId, Instant instante) {
        LocalDateTime ahora = LocalDateTime.now();
        List<mt_TareaTramo> recientes = tramoRepository.ultimosCerrados(usuarioId, PageRequest.of(0, 50));
        Optional<mt_TareaTramo> abierto = tramoRepository.buscarAbierto(usuarioId);
        Long actualId = abierto.map(t -> t.getTarea().getId())
                .orElse(recientes.isEmpty() ? null : recientes.get(0).getTarea().getId());
        boolean actualEsActividad = abierto.map(t -> esActividad(t.getTarea()))
                .orElse(!recientes.isEmpty() && esActividad(recientes.get(0).getTarea()));
        LocalDateTime desde = ahora.minusHours(MAX_HORAS_TRAMO);
        Long destino = null;
        for (mt_TareaTramo t : recientes) {
            mt_Tarea tarea = t.getTarea();
            if (t.getFin() == null || t.getFin().isBefore(desde)) {
                break;
            }
            if (tarea.getId().equals(actualId) || completada(tarea) || !puedeTrabajar(tarea, usuarioId)) {
                continue;
            }
            if (actualEsActividad && esActividad(tarea)) {
                continue;
            }
            destino = tarea.getId();
            break;
        }
        if (destino == null) {
            throw new IllegalStateException("No hay ninguna tarea anterior a la que volver");
        }
        return iniciar(destino, usuarioId, instante);
    }

    /** Se trabaja en las tareas propias y en las repetitivas compartidas. */
    private boolean puedeTrabajar(mt_Tarea tarea, Integer usuarioId) {
        return tarea.getUsuarioAsignado() != null ? usuarioId.equals(tarea.getUsuarioAsignado().getId()) : tareaService.esCompartida(tarea);
    }

    private boolean esActividad(mt_Tarea tarea) {
        return tiposSubcategoria != null && tarea.getCategoria() != null && tarea.getSubcategoria() != null
                && tiposSubcategoria.esGeneral(tarea.getCategoria().getId(), tarea.getSubcategoria().getId());
    }

    /** Estado actual. Cierra por el camino el tramo olvidado o el de una tarea ya completada. */
    @Transactional
    public TiempoDTO.Estado estadoActual(Integer usuarioId) {
        return estado(usuarioId, LocalDateTime.now());
    }

    /** Tiempo trabajado entre dos fechas (inclusivas), por tarea. Con {@code usuarioId} nulo, el de todos los trabajadores. */
    public TiempoDTO.Resumen resumen(Integer usuarioId, LocalDate desde, LocalDate hasta) {
        if (desde == null || hasta == null || hasta.isBefore(desde)) {
            throw new IllegalArgumentException("El rango de fechas no es válido");
        }
        if (Duration.between(desde.atStartOfDay(), hasta.atStartOfDay()).toDays() > MAX_DIAS_RESUMEN) {
            throw new IllegalArgumentException("El rango no puede superar " + MAX_DIAS_RESUMEN + " días");
        }
        LocalDateTime ini = desde.atStartOfDay();
        LocalDateTime fin = hasta.plusDays(1).atStartOfDay();
        LocalDateTime ahora = LocalDateTime.now();
        Map<Long, long[]> porTarea = new LinkedHashMap<>();
        Map<Long, String> titulos = new LinkedHashMap<>();
        Map<LocalDate, Long> porDia = new TreeMap<>();
        long total = 0;
        for (mt_TareaTramo t : usuarioId != null ? tramoRepository.solapados(usuarioId, ini, fin) : tramoRepository.solapadosDeTodos(ini, fin)) {
            long seg = segundosEn(t, ini, fin, ahora);
            if (seg <= 0) {
                continue;
            }
            for (LocalDate d = t.getInicio().toLocalDate().isAfter(desde) ? t.getInicio().toLocalDate() : desde;
                 !d.isAfter(hasta); d = d.plusDays(1)) {
                long segDia = segundosEn(t, d.atStartOfDay(), d.plusDays(1).atStartOfDay(), ahora);
                if (segDia > 0) {
                    porDia.merge(d, segDia, Long::sum);
                } else if (d.atStartOfDay().isAfter(t.getFin() != null ? t.getFin() : ahora)) {
                    break;
                }
            }
            total += seg;
            porTarea.computeIfAbsent(t.getTarea().getId(), k -> new long[1])[0] += seg;
            titulos.put(t.getTarea().getId(), t.getTarea().getTitulo());
        }
        List<TiempoDTO.PorTarea> tareas = porTarea.entrySet().stream()
                .map(e -> new TiempoDTO.PorTarea(e.getKey(), titulos.get(e.getKey()), e.getValue()[0]))
                .sorted((a, b) -> Long.compare(b.getSegundos(), a.getSegundos()))
                .toList();
        List<TiempoDTO.PorDia> dias = porDia.entrySet().stream()
                .map(e -> new TiempoDTO.PorDia(e.getKey(), e.getValue()))
                .toList();
        return new TiempoDTO.Resumen(usuarioId, ini, fin.minusSeconds(1), total, tareas, dias);
    }

    // ---------------------------------------------------------------------------------------------------------------

    private TiempoDTO.Estado estado(Integer usuarioId, LocalDateTime ahora) {
        Optional<mt_TareaTramo> abierto = tramoRepository.buscarAbierto(usuarioId);
        if (abierto.isPresent() && terminado(abierto.get(), ahora)) {
            cerrarPorOlvido(abierto.get(), ahora);
            abierto = Optional.empty();
        }
        List<mt_TareaTramo> ultimos = tramoRepository.ultimosCerrados(usuarioId, PageRequest.of(0, 1));
        mt_Tarea ultima = ultimos.isEmpty() ? null : ultimos.get(0).getTarea();
        boolean ultimaValida = ultima != null && !completada(ultima);
        Long ultimaId = ultimaValida ? ultima.getId() : null;
        String ultimaTitulo = ultimaValida ? ultima.getTitulo() : null;

        if (abierto.isEmpty()) {
            return new TiempoDTO.Estado(false, null, null, null, 0, 0, ultimaId, ultimaTitulo);
        }
        mt_TareaTramo t = abierto.get();
        LocalDateTime hoy = LocalDate.now().atStartOfDay();
        long hoyTarea = tramoRepository.solapados(usuarioId, hoy, hoy.plusDays(1)).stream()
                .filter(x -> x.getTarea().getId().equals(t.getTarea().getId()))
                .mapToLong(x -> segundosEn(x, hoy, hoy.plusDays(1), ahora))
                .filter(s -> s > 0)
                .sum();
        long enTramo = Math.max(0, Duration.between(t.getInicio(), ahora).getSeconds());
        return new TiempoDTO.Estado(true, t.getTarea().getId(), t.getTarea().getTitulo(), t.getInicio(),
                enTramo, hoyTarea, ultimaId, ultimaTitulo);
    }

    private static boolean completada(mt_Tarea tarea) {
        return tarea.getEstado() != null && Boolean.TRUE.equals(tarea.getEstado().getEstadoFinal());
    }

    /** Hasta cuándo puede llegar un tramo abierto: su máximo, o antes si la tarea se completó. */
    static LocalDateTime limiteCierre(mt_TareaTramo t) {
        LocalDateTime max = t.getInicio().plusHours(MAX_HORAS_TRAMO);
        mt_Tarea tarea = t.getTarea();
        if (!completada(tarea)) {
            return max;
        }
        LocalDateTime fin = tarea.getFechaFinalizacion();
        if (fin == null || fin.isBefore(t.getInicio())) {
            return t.getInicio();
        }
        return fin.isBefore(max) ? fin : max;
    }

    /** Segundos totales de los tramos de una tarea (el abierto cuenta hasta ahora o hasta su límite). */
    static long segundosTotales(List<mt_TareaTramo> tramos, LocalDateTime ahora) {
        return segundosEnPeriodo(tramos, LocalDateTime.of(2000, 1, 1, 0, 0), LocalDateTime.of(2999, 12, 31, 0, 0), ahora);
    }

    /** Segundos de los tramos de una tarea dentro del mes de {@code ahora}. */
    static long segundosDelMes(List<mt_TareaTramo> tramos, LocalDateTime ahora) {
        YearMonth mes = YearMonth.from(ahora);
        return segundosEnPeriodo(tramos, inicioDe(mes), inicioDe(mes.plusMonths(1)), ahora);
    }

    /** El tiempo de una tarea mes a mes (de todas las personas), del más reciente al más antiguo; solo los meses con tiempo. */
    public List<TiempoDTO.PorMes> porMeses(Long tareaId) {
        LocalDateTime ahora = LocalDateTime.now();
        Map<YearMonth, Long> meses = new TreeMap<>(Comparator.reverseOrder());
        for (mt_TareaTramo t : tramoRepository.deLaTarea(tareaId)) {
            LocalDateTime fin = t.getFin() != null ? t.getFin() : min(ahora, limiteCierre(t));
            // Un tramo que cruza el cambio de mes reparte su tiempo entre los dos
            for (YearMonth mes = YearMonth.from(t.getInicio()); !mes.isAfter(YearMonth.from(fin)); mes = mes.plusMonths(1)) {
                long seg = segundosEn(t, inicioDe(mes), inicioDe(mes.plusMonths(1)), ahora);
                if (seg > 0) {
                    meses.merge(mes, seg, Long::sum);
                }
            }
        }
        return meses.entrySet().stream().map(e -> new TiempoDTO.PorMes(e.getKey().toString(), e.getValue())).toList();
    }

    /** El tiempo de las actividades internas por actividad, persona y mes, en los {@code meses} que acaban en {@code ultimo}. */
    public List<TiempoDTO.InternaPorMes> internasPorMes(YearMonth ultimo, int meses) {
        record Clave(String actividad, Integer usuarioId, String persona) {
        }
        return sumarPorMes(ultimo, meses, tareaService::esActividadInterna,
                t -> new Clave(t.getTarea().getSubcategoria().getNombre(), t.getUsuario().getId(), t.getUsuario().getNombre()))
                .entrySet().stream()
                .map(e -> new TiempoDTO.InternaPorMes(e.getKey().de().actividad(), e.getKey().de().usuarioId(), e.getKey().de().persona(),
                        e.getKey().mes().toString(), e.getValue()))
                .toList();
    }

    /** CIF de los clientes potenciales. Opcional: sin él, cada potencial es su nombre. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TareaPotencialService potenciales;

    /**
     * El tiempo dedicado a cada cliente por tipo de trabajo, persona y mes, en los {@code meses} que acaban en {@code ultimo}. Lo que
     * se quedó en una tarea general va sin cliente y sin persona: cuenta en el mes, pero no señala a nadie.
     */
    public List<TiempoDTO.ClientePorMes> clientesPorMes(YearMonth ultimo, int meses) {
        record Clave(Integer clienteId, String cliente, String cif, String categoria, String tipo, Integer usuarioId, String persona) {
        }
        Map<Long, TareaPotencialService.Identidad> identidades = potenciales != null ? potenciales.identidades() : Map.of();
        return sumarPorMes(ultimo, meses,
                tarea -> tarea.getClienteRelacionado() != null || tarea.getClientePotencialNombre() != null
                        || tareaService.esGeneralSinCliente(tarea),
                t -> {
                    mt_Tarea tarea = t.getTarea();
                    var cliente = tarea.getClienteRelacionado();
                    var potencial = cliente == null ? identidades.get(tarea.getId()) : null;
                    boolean general = cliente == null && tarea.getClientePotencialNombre() == null;
                    return new Clave(cliente != null ? cliente.getId() : null,
                            cliente != null ? cliente.getNombre() : potencial != null ? potencial.nombre() : tarea.getClientePotencialNombre(),
                            potencial != null ? potencial.cif() : null,
                            tarea.getCategoria() != null ? tarea.getCategoria().getNombre() : "Sin categoría",
                            tarea.getSubcategoria() != null ? tarea.getSubcategoria().getNombre() : "Sin subcategoría",
                            general ? null : t.getUsuario().getId(), general ? null : t.getUsuario().getNombre());
                })
                .entrySet().stream()
                .map(e -> {
                    Clave c = e.getKey().de();
                    return new TiempoDTO.ClientePorMes(c.clienteId(), c.cliente(), c.categoria(), c.tipo(), c.usuarioId(), c.persona(),
                            e.getKey().mes().toString(), e.getValue(), c.cif());
                })
                .toList();
    }

    private record EnMes<K>(K de, YearMonth mes) {
    }

    /** Suma por mes, y por lo que diga {@code clave}, los tramos de todas las personas en las tareas que cumplen {@code incluir}. */
    private <K> Map<EnMes<K>, Long> sumarPorMes(YearMonth ultimo, int meses, java.util.function.Predicate<mt_Tarea> incluir,
                                                java.util.function.Function<mt_TareaTramo, K> clave) {
        YearMonth primero = ultimo.minusMonths(meses - 1L);
        LocalDateTime ahora = LocalDateTime.now();
        Map<EnMes<K>, Long> suma = new LinkedHashMap<>();
        for (mt_TareaTramo t : tramoRepository.solapadosDeTodos(inicioDe(primero), inicioDe(ultimo.plusMonths(1)))) {
            if (!incluir.test(t.getTarea())) {
                continue;
            }
            K de = clave.apply(t);
            for (YearMonth mes = primero; !mes.isAfter(ultimo); mes = mes.plusMonths(1)) {
                long seg = segundosEn(t, inicioDe(mes), inicioDe(mes.plusMonths(1)), ahora);
                if (seg > 0) {
                    suma.merge(new EnMes<>(de, mes), seg, Long::sum);
                }
            }
        }
        return suma;
    }

    private static LocalDateTime inicioDe(YearMonth mes) {
        return mes.atDay(1).atStartOfDay();
    }

    static long segundosEnPeriodo(List<mt_TareaTramo> tramos, LocalDateTime desde, LocalDateTime hasta, LocalDateTime ahora) {
        return tramos.stream()
                .mapToLong(t -> segundosEn(t, desde, hasta, ahora))
                .filter(s -> s > 0)
                .sum();
    }

    /** Instante de una acción: el recibido (hecho sin conexión) acotado entre el último tramo cerrado y ahora, y 24 h atrás como mucho. */
    private LocalDateTime momento(Integer usuarioId, Instant instante, LocalDateTime ahora) {
        if (instante == null) {
            return ahora;
        }
        LocalDateTime m = LocalDateTime.ofInstant(instante, java.time.ZoneId.systemDefault());
        LocalDateTime minimo = ahora.minusHours(24);
        if (m.isAfter(ahora)) {
            m = ahora;
        } else if (m.isBefore(minimo)) {
            m = minimo;
        }
        List<mt_TareaTramo> ultimo = tramoRepository.ultimosCerrados(usuarioId, org.springframework.data.domain.PageRequest.of(0, 1));
        if (!ultimo.isEmpty() && ultimo.get(0).getFin() != null && m.isBefore(ultimo.get(0).getFin())) {
            m = ultimo.get(0).getFin();
        }
        return m;
    }

    /** Un tramo abierto que ya no debería seguir corriendo (olvidado o de una tarea completada). */
    static boolean terminado(mt_TareaTramo t, LocalDateTime ahora) {
        return !limiteCierre(t).isAfter(ahora);
    }

    private void cerrarPorOlvido(mt_TareaTramo t, LocalDateTime ahora) {
        LocalDateTime limite = limiteCierre(t);
        t.setFin(limite.isAfter(ahora) ? ahora : limite);
        t.setCierre(completada(t.getTarea()) ? mt_TareaTramo.CIERRE_COMPLETADA : mt_TareaTramo.CIERRE_CADUCADO);
        tramoRepository.saveAndFlush(t);
    }

    private void cerrar(mt_TareaTramo t, LocalDateTime ahora, String motivo) {
        if (terminado(t, ahora)) {
            cerrarPorOlvido(t, ahora);
            return;
        }
        t.setFin(ahora);
        t.setCierre(motivo);
        tramoRepository.save(t);
    }

    /** Segundos del tramo dentro de [ini, fin). Un tramo abierto cuenta hasta su límite o hasta ahora. */
    static long segundosEn(mt_TareaTramo t, LocalDateTime ini, LocalDateTime fin, LocalDateTime ahora) {
        LocalDateTime finTramo = t.getFin() != null ? t.getFin() : min(ahora, limiteCierre(t));
        LocalDateTime a = t.getInicio().isAfter(ini) ? t.getInicio() : ini;
        LocalDateTime b = min(finTramo, fin);
        return Duration.between(a, b).getSeconds();
    }

    private static LocalDateTime min(LocalDateTime a, LocalDateTime b) {
        return a.isBefore(b) ? a : b;
    }
}
