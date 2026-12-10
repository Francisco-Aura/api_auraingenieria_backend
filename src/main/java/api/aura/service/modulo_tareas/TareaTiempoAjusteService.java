package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.TiempoAjusteDTO;
import api.aura.dto.modulo_tareas.TiempoDTO;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaAjuste;
import api.aura.entity.modulo_tareas.mt_TareaTramo;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_TareaAjusteRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Ajustes manuales del tiempo por tarea (solo administradores; lo exige el controlador; el resto los pide con
 * {@link TareaTiempoSolicitudService}). Hay dos: pasar minutos de una tarea
 * a otra el mismo día, que no cambia el total del usuario, y añadir tiempo a una tarea. Ninguna operación borra ni reduce
 * el tiempo medido por el Workmeter; lo único que se quita es lo que se añadió a mano.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TareaTiempoAjusteService {

    static final int MAX_MINUTOS_REDISTRIBUIR = 24 * 60;
    static final int MAX_MOTIVO = 250;

    private final mt_TareaTramoRepository tramoRepository;
    private final mt_TareaRepository tareaRepository;
    private final UsuarioRepository usuarioRepository;
    private final mt_TareaAjusteRepository ajusteRepository;
    private final TareaService tareaService;

    /**
     * Pasa {@code minutos} del tiempo cerrado de {@code origenTareaId} a {@code destinoTareaId} en el día {@code fecha}. El
     * destino tiene que ser una tarea del usuario, de trabajo continuo o en la que ya trabajó ese día. Se recorta por el final de los tramos más
     * recientes del origen, de modo que el total del usuario ese día queda exactamente igual.
     */
    @Transactional
    public TiempoAjusteDTO.Dia redistribuir(Integer autorId, Integer usuarioId, LocalDate fecha, Long origenTareaId,
                                            Long destinoTareaId, Integer minutos, String motivo) {
        return redistribuir(autorId, usuarioId, fecha, origenTareaId, destinoTareaId, minutos, motivo, null, false);
    }

    /**
     * Como el anterior, pero con {@code tramoId} los minutos salen solo de ese tramo. Pedir todos sus minutos enteros lo mueve
     * completo, sin dejar atrás los segundos sueltos. Salen del final del tramo o, con {@code desdeInicio}, de su principio.
     */
    @Transactional
    public TiempoAjusteDTO.Dia redistribuir(Integer autorId, Integer usuarioId, LocalDate fecha, Long origenTareaId,
                                            Long destinoTareaId, Integer minutos, String motivo, Long tramoId,
                                            boolean desdeInicio) {
        String nota = motivo(motivo);
        Reparto reparto = comprobarReparto(usuarioId, fecha, origenTareaId, destinoTareaId, minutos, tramoId, desdeInicio, true);
        mt_Tarea destino = reparto.destino();
        List<mt_TareaTramo> candidatos = reparto.candidatos();
        LocalDateTime ini = fecha.atStartOfDay();
        LocalDateTime ahora = LocalDateTime.now();
        long pedido = minutos * 60L;

        long restante = pedido;
        for (mt_TareaTramo t : candidatos) {
            if (restante <= 0) {
                break;
            }
            long enDia = parteDelDia(t, ini);
            if (enDia <= 0) {
                continue;
            }
            if (tramoId != null && restante == enDia / 60 * 60) {
                pedido = restante = enDia;
            }
            long toma = Math.min(enDia, restante);
            long largo = Duration.between(t.getInicio(), t.getFin()).getSeconds();
            if (toma >= largo) {
                t.setTarea(destino);
                t.setCierre(mt_TareaTramo.CIERRE_AJUSTE);
                tramoRepository.save(t);
            } else if (desdeInicio) {
                // El principio pasa al destino y el tramo se queda con el resto
                LocalDateTime inicioAntiguo = t.getInicio();
                LocalDateTime corte = inicioAntiguo.plusSeconds(toma);
                t.setInicio(corte);
                t.setCierre(mt_TareaTramo.CIERRE_AJUSTE);
                tramoRepository.save(t);
                tramoRepository.save(mt_TareaTramo.builder()
                        .tarea(destino)
                        .usuario(t.getUsuario())
                        .inicio(inicioAntiguo)
                        .fin(corte)
                        .cierre(mt_TareaTramo.CIERRE_AJUSTE)
                        .build());
            } else {
                LocalDateTime finAntiguo = t.getFin();
                LocalDateTime corte = finAntiguo.minusSeconds(toma);
                t.setFin(corte);
                t.setCierre(mt_TareaTramo.CIERRE_AJUSTE);
                tramoRepository.save(t);
                tramoRepository.save(mt_TareaTramo.builder()
                        .tarea(destino)
                        .usuario(t.getUsuario())
                        .inicio(corte)
                        .fin(finAntiguo)
                        .cierre(mt_TareaTramo.CIERRE_AJUSTE)
                        .build());
            }
            restante -= toma;
        }
        tramoRepository.flush();

        ajusteRepository.save(mt_TareaAjuste.builder()
                .usuarioId(usuarioId)
                .autorId(autorId)
                .dia(fecha)
                .tipo(mt_TareaAjuste.REDISTRIBUIR)
                .tareaOrigenId(origenTareaId)
                .tareaDestinoId(destinoTareaId)
                .segundos(pedido)
                .motivo(nota)
                .creadoEl(ahora)
                .build());
        return dia(usuarioId, fecha);
    }

    /**
     * Lanza la misma excepción que {@link #redistribuir} si ese reparto no se puede hacer; no cambia nada. Con {@code tramoId}
     * devuelve ese tramo; sin él, null.
     */
    public mt_TareaTramo comprobarRedistribuir(Integer usuarioId, LocalDate fecha, Long origenTareaId, Long destinoTareaId,
                                               Integer minutos, Long tramoId, boolean desdeInicio) {
        Reparto reparto = comprobarReparto(usuarioId, fecha, origenTareaId, destinoTareaId, minutos, tramoId, desdeInicio, false);
        return tramoId == null ? null : reparto.candidatos().get(0);
    }

    private record Reparto(mt_Tarea destino, List<mt_TareaTramo> candidatos) {
    }

    private Reparto comprobarReparto(Integer usuarioId, LocalDate fecha, Long origenTareaId, Long destinoTareaId,
                                     Integer minutos, Long tramoId, boolean desdeInicio, boolean bloquear) {
        if (usuarioId == null || fecha == null || origenTareaId == null || destinoTareaId == null) {
            throw new IllegalArgumentException("Faltan datos: usuario, día y las dos tareas");
        }
        if (minutos == null || minutos < 1 || minutos > MAX_MINUTOS_REDISTRIBUIR) {
            throw new IllegalArgumentException("Los minutos deben estar entre 1 y " + MAX_MINUTOS_REDISTRIBUIR);
        }
        if (origenTareaId.equals(destinoTareaId)) {
            throw new IllegalArgumentException("La tarea de origen y la de destino deben ser distintas");
        }
        existeUsuario(usuarioId);
        tareaRepository.findById(origenTareaId).orElseThrow(() -> new IllegalArgumentException("La tarea de origen no existe"));
        mt_Tarea destino = tareaRepository.findById(destinoTareaId)
                .orElseThrow(() -> new IllegalArgumentException("La tarea de destino no existe"));

        LocalDateTime ini = fecha.atStartOfDay();
        LocalDateTime finDia = ini.plusDays(1);
        LocalDateTime ahora = LocalDateTime.now();
        if (bloquear) {
            // Se bloquea el tramo corriendo para no chocar con el cronómetro del propio usuario
            tramoRepository.buscarAbiertoBloqueando(usuarioId);
        }
        List<mt_TareaTramo> delDia = tramoRepository.solapados(usuarioId, ini, finDia);

        boolean destinoTrabajado = delDia.stream().anyMatch(t -> t.getTarea().getId().equals(destinoTareaId)
                && TareaTiempoService.segundosEn(t, ini, finDia, ahora) > 0);
        // También vale una que no se llegó a arrancar ese día: olvidarse de cambiar de tarea es el error corriente
        boolean destinoSuyo = destino.getUsuarioAsignado() != null ? usuarioId.equals(destino.getUsuarioAsignado().getId())
                : tareaService.esCompartida(destino);
        if (!destinoTrabajado && !destinoSuyo) {
            throw new IllegalArgumentException(
                    "El destino debe ser una tarea del usuario, de trabajo continuo o trabajada ese día");
        }

        // Solo tiempo cerrado del origen, y que no pase del final del día
        List<mt_TareaTramo> candidatos = delDia.stream()
                .filter(t -> t.getTarea().getId().equals(origenTareaId) && t.getFin() != null && !t.getFin().isAfter(finDia))
                .filter(t -> tramoId == null || tramoId.equals(t.getId()))
                .sorted((a, b) -> b.getFin().compareTo(a.getFin()))
                .toList();
        long disponible = candidatos.stream().mapToLong(t -> parteDelDia(t, ini)).filter(s -> s > 0).sum();
        if (tramoId != null && candidatos.isEmpty()) {
            throw new IllegalArgumentException("Ese tramo ya no tiene tiempo cerrado en la tarea de origen ese día");
        }
        if (disponible < minutos * 60L) {
            throw new IllegalArgumentException((tramoId == null ? "La tarea de origen" : "Ese tramo") + " solo tiene " + (disponible / 60)
                    + " min cerrados ese día, no se pueden pasar " + minutos);
        }
        if (desdeInicio && (tramoId == null || candidatos.get(0).getInicio().isBefore(ini))) {
            throw new IllegalArgumentException(tramoId == null ? "Para pasar los primeros minutos hay que indicar el tramo"
                    : "Ese tramo empezó el día anterior: solo se pueden pasar sus últimos minutos");
        }
        return new Reparto(destino, candidatos);
    }

    /**
     * Añade a una tarea el tiempo entre {@code inicio} y {@code fin} del usuario. No puede solaparse con ningún tiempo que
     * ya tenga (se contaría dos veces), ni estar en el futuro, ni pasar de 12 h.
     */
    @Transactional
    public TiempoAjusteDTO.Dia anadir(Integer autorId, Integer usuarioId, Long tareaId, LocalDateTime inicio,
                                      LocalDateTime fin, String motivo) {
        String nota = motivo(motivo);
        Periodo periodo = comprobarPeriodo(usuarioId, tareaId, inicio, fin, true);
        Usuario usuario = periodo.usuario();
        mt_Tarea tarea = periodo.tarea();
        LocalDateTime ahora = LocalDateTime.now();
        tramoRepository.save(mt_TareaTramo.builder()
                .tarea(tarea)
                .usuario(usuario)
                .inicio(inicio)
                .fin(fin)
                .cierre(mt_TareaTramo.CIERRE_ANADIDO)
                .build());
        tramoRepository.flush();

        ajusteRepository.save(mt_TareaAjuste.builder()
                .usuarioId(usuarioId)
                .autorId(autorId)
                .dia(inicio.toLocalDate())
                .tipo(mt_TareaAjuste.ANADIR)
                .tareaDestinoId(tareaId)
                .inicio(inicio)
                .fin(fin)
                .segundos(Duration.between(inicio, fin).getSeconds())
                .motivo(nota)
                .creadoEl(ahora)
                .build());
        return dia(usuarioId, inicio.toLocalDate());
    }

    /** Lanza la misma excepción que {@link #anadir} si ese periodo no se puede añadir; no cambia nada. */
    public void comprobarAnadir(Integer usuarioId, Long tareaId, LocalDateTime inicio, LocalDateTime fin) {
        comprobarPeriodo(usuarioId, tareaId, inicio, fin, false);
    }

    private record Periodo(Usuario usuario, mt_Tarea tarea) {
    }

    private Periodo comprobarPeriodo(Integer usuarioId, Long tareaId, LocalDateTime inicio, LocalDateTime fin, boolean bloquear) {
        if (usuarioId == null || tareaId == null || inicio == null || fin == null) {
            throw new IllegalArgumentException("Faltan datos: usuario, tarea, inicio y fin");
        }
        if (!fin.isAfter(inicio)) {
            throw new IllegalArgumentException("El fin debe ser posterior al inicio");
        }
        if (fin.isAfter(LocalDateTime.now())) {
            throw new IllegalArgumentException("No se puede añadir tiempo en el futuro");
        }
        if (Duration.between(inicio, fin).compareTo(Duration.ofHours(TareaTiempoService.MAX_HORAS_TRAMO)) > 0) {
            throw new IllegalArgumentException("No se puede añadir más de " + TareaTiempoService.MAX_HORAS_TRAMO + " h de una vez");
        }
        Usuario usuario = existeUsuario(usuarioId);
        mt_Tarea tarea = tareaRepository.findById(tareaId).orElseThrow(() -> new IllegalArgumentException("La tarea no existe"));
        if (bloquear) {
            tramoRepository.buscarAbiertoBloqueando(usuarioId);
        }
        if (!tramoRepository.solapados(usuarioId, inicio, fin).isEmpty()) {
            throw new IllegalStateException("Ese periodo se solapa con tiempo que el usuario ya tiene registrado");
        }
        return new Periodo(usuario, tarea);
    }

    /** Deshace un tiempo añadido a mano. El tiempo medido no se borra nunca. */
    @Transactional
    public TiempoAjusteDTO.Dia quitarAnadido(Integer autorId, Long tramoId) {
        mt_TareaTramo tramo = tramoAnadido(tramoId);
        Integer usuarioId = tramo.getUsuario().getId();
        LocalDate dia = tramo.getInicio().toLocalDate();
        ajusteRepository.save(mt_TareaAjuste.builder()
                .usuarioId(usuarioId)
                .autorId(autorId)
                .dia(dia)
                .tipo(mt_TareaAjuste.QUITAR_ANADIDO)
                .tareaOrigenId(tramo.getTarea().getId())
                .inicio(tramo.getInicio())
                .fin(tramo.getFin())
                .segundos(Duration.between(tramo.getInicio(), tramo.getFin()).getSeconds())
                .creadoEl(LocalDateTime.now())
                .build());
        tramoRepository.delete(tramo);
        tramoRepository.flush();
        return dia(usuarioId, dia);
    }

    /** El tramo, si es de los que se pueden quitar: añadido a mano. */
    public mt_TareaTramo tramoAnadido(Long tramoId) {
        mt_TareaTramo tramo = tramoRepository.findById(tramoId)
                .orElseThrow(() -> new IllegalArgumentException("El tramo no existe"));
        if (!mt_TareaTramo.CIERRE_ANADIDO.equals(tramo.getCierre()) || tramo.getFin() == null) {
            throw new IllegalStateException("Solo se puede quitar el tiempo añadido a mano: el tiempo medido no se borra");
        }
        return tramo;
    }

    /** Tramos de un usuario en un día, el total por tarea y los ajustes registrados. */
    public TiempoAjusteDTO.Dia dia(Integer usuarioId, LocalDate fecha) {
        if (usuarioId == null || fecha == null) {
            throw new IllegalArgumentException("Faltan datos: usuario y día");
        }
        LocalDateTime ini = fecha.atStartOfDay();
        LocalDateTime finDia = ini.plusDays(1);
        LocalDateTime ahora = LocalDateTime.now();

        List<TiempoAjusteDTO.Tramo> tramos = new java.util.ArrayList<>();
        Map<Long, long[]> porTarea = new LinkedHashMap<>();
        Map<Long, String> titulos = new HashMap<>();
        long total = 0;
        for (mt_TareaTramo t : tramoRepository.solapados(usuarioId, ini, finDia)) {
            long seg = TareaTiempoService.segundosEn(t, ini, finDia, ahora);
            if (seg <= 0) {
                continue;
            }
            Long tareaId = t.getTarea().getId();
            tramos.add(new TiempoAjusteDTO.Tramo(t.getId(), tareaId, t.getTarea().getTitulo(), t.getInicio(), t.getFin(), seg,
                    t.getCierre(), mt_TareaTramo.CIERRE_ANADIDO.equals(t.getCierre()),
                    t.getTarea().getCategoria() != null ? t.getTarea().getCategoria().getNombre() : null,
                    t.getTarea().getSubcategoria() != null ? t.getTarea().getSubcategoria().getNombre() : null));
            porTarea.computeIfAbsent(tareaId, k -> new long[1])[0] += seg;
            titulos.put(tareaId, t.getTarea().getTitulo());
            total += seg;
        }
        List<TiempoDTO.PorTarea> tareas = porTarea.entrySet().stream()
                .map(e -> new TiempoDTO.PorTarea(e.getKey(), titulos.get(e.getKey()), e.getValue()[0]))
                .sorted((a, b) -> Long.compare(b.getSegundos(), a.getSegundos()))
                .toList();
        return new TiempoAjusteDTO.Dia(usuarioId, fecha, total, tramos, tareas, ajustesDelDia(usuarioId, fecha),
                tramos.isEmpty() ? ultimoDiaConTiempo(usuarioId, ini) : null);
    }

    private LocalDate ultimoDiaConTiempo(Integer usuarioId, LocalDateTime antes) {
        return tramoRepository.findTop20ByUsuario_IdAndInicioBeforeAndFinIsNotNullOrderByInicioDesc(usuarioId, antes).stream()
                // Un tramo de menos de un segundo no cuenta: su día se vería igual de vacío
                .filter(t -> Duration.between(t.getInicio(), t.getFin()).getSeconds() > 0)
                // El día en que termina, que es posterior al de inicio si cruzó la medianoche
                .map(t -> t.getFin().minusNanos(1).toLocalDate())
                .findFirst()
                .orElse(null);
    }

    private List<TiempoAjusteDTO.Ajuste> ajustesDelDia(Integer usuarioId, LocalDate fecha) {
        List<mt_TareaAjuste> ajustes = ajusteRepository.findByUsuarioIdAndDiaOrderByCreadoElDescIdDesc(usuarioId, fecha);
        if (ajustes.isEmpty()) {
            return List.of();
        }
        Set<Integer> autores = new HashSet<>();
        Set<Long> ids = new HashSet<>();
        for (mt_TareaAjuste a : ajustes) {
            autores.add(a.getAutorId());
            if (a.getTareaOrigenId() != null) {
                ids.add(a.getTareaOrigenId());
            }
            if (a.getTareaDestinoId() != null) {
                ids.add(a.getTareaDestinoId());
            }
        }
        Map<Integer, String> nombres = new HashMap<>();
        usuarioRepository.findAllById(autores).forEach(u -> nombres.put(u.getId(), u.getNombre()));
        Map<Long, String> titulos = new HashMap<>();
        tareaRepository.findAllById(ids).forEach(t -> titulos.put(t.getId(), t.getTitulo()));
        return ajustes.stream()
                .map(a -> new TiempoAjusteDTO.Ajuste(a.getId(), a.getTipo(), a.getAutorId(), nombres.get(a.getAutorId()),
                        a.getTareaOrigenId(), titulos.get(a.getTareaOrigenId()), a.getTareaDestinoId(),
                        titulos.get(a.getTareaDestinoId()), a.getInicio(), a.getFin(), a.getSegundos(), a.getMotivo(),
                        a.getCreadoEl()))
                .toList();
    }

    /** Segundos de un tramo cerrado que caen dentro del día que empieza en {@code iniDia}. */
    private static long parteDelDia(mt_TareaTramo t, LocalDateTime iniDia) {
        LocalDateTime desde = t.getInicio().isAfter(iniDia) ? t.getInicio() : iniDia;
        return Duration.between(desde, t.getFin()).getSeconds();
    }

    private Usuario existeUsuario(Integer usuarioId) {
        return usuarioRepository.findById(usuarioId).orElseThrow(() -> new IllegalArgumentException("El usuario no existe"));
    }

    static String motivo(String motivo) {
        if (motivo == null || motivo.isBlank()) {
            return null;
        }
        String m = motivo.trim();
        if (m.length() > MAX_MOTIVO) {
            throw new IllegalArgumentException("El motivo no puede pasar de " + MAX_MOTIVO + " caracteres");
        }
        return m;
    }
}
