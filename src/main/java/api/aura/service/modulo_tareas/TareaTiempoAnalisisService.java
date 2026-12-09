package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.AnalisisTiempoDTO;
import api.aura.entity.Cliente;
import api.aura.entity.Servicio;
import api.aura.entity.modulo_tareas.mt_Categoria;
import api.aura.entity.modulo_tareas.mt_CosteHora;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaTramo;
import api.aura.repository.ServicioRepository;
import api.aura.repository.modulo_tareas.mt_CosteHoraRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.stream.Collectors;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Análisis del tiempo de los tramos de cronómetro para las gráficas: categorías, vencidas, franjas y rentabilidad. */
@Service
@RequiredArgsConstructor
public class TareaTiempoAnalisisService {

    private static final long MAX_DIAS = 366;
    private static final String SIN_CATEGORIA = "Sin categoría";

    private final mt_TareaTramoRepository tramoRepository;
    private final mt_TareaRepository tareaRepository;
    private final ServicioRepository servicioRepository;
    private final mt_CosteHoraRepository costeRepository;

    /** CIF de los clientes potenciales. Opcional: sin él, cada potencial es su nombre. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TareaPotencialService potenciales;

    private record Dedicado(String categoria, String tipo, Integer clienteId, String cliente, String cif, Integer usuarioId, String persona) {
    }

    /** Tiempo de un trabajador (o de todos, con {@code usuarioId} nulo) entre dos fechas (inclusivas) por categoría y franja horaria, y resumen de las tareas vencidas. */
    @Transactional(readOnly = true)
    public AnalisisTiempoDTO.Analisis analizar(Integer usuarioId, LocalDate desde, LocalDate hasta) {
        LocalDateTime[] rango = rango(desde, hasta);
        LocalDateTime ini = rango[0];
        LocalDateTime fin = rango[1];
        LocalDateTime ahora = LocalDateTime.now();

        Map<Long, long[]> porCategoria = new LinkedHashMap<>();
        Map<Long, String> nombres = new LinkedHashMap<>();
        long[] porHora = new long[24];
        List<Map<Long, long[]>> tareasPorHora = new ArrayList<>();
        Map<Long, String> titulos = new LinkedHashMap<>();
        for (int h = 0; h < 24; h++) {
            tareasPorHora.add(new LinkedHashMap<>());
        }
        long total = 0;
        Map<Dedicado, Long> dedicado = new LinkedHashMap<>();
        Map<Long, TareaPotencialService.Identidad> identidades = potenciales != null ? potenciales.identidades() : Map.of();
        Map<LocalDate, Long> porDia = new java.util.TreeMap<>();
        Map<Integer, long[]> porTrabajador = new LinkedHashMap<>();
        Map<Integer, String> nombresTrabajador = new LinkedHashMap<>();
        Map<Integer, Map<Long, long[]>> categoriasTrabajador = new LinkedHashMap<>();

        for (mt_TareaTramo t : usuarioId != null ? tramoRepository.solapados(usuarioId, ini, fin) : tramoRepository.solapadosDeTodos(ini, fin)) {
            long seg = TareaTiempoService.segundosEn(t, ini, fin, ahora);
            if (seg <= 0) {
                continue;
            }
            total += seg;
            porTrabajador.computeIfAbsent(t.getUsuario().getId(), k -> new long[1])[0] += seg;
            nombresTrabajador.putIfAbsent(t.getUsuario().getId(), t.getUsuario().getNombre());
            for (LocalDate d = t.getInicio().toLocalDate().isAfter(desde) ? t.getInicio().toLocalDate() : desde; !d.isAfter(hasta); d = d.plusDays(1)) {
                long segDia = TareaTiempoService.segundosEn(t, d.atStartOfDay(), d.plusDays(1).atStartOfDay(), ahora);
                if (segDia > 0) {
                    porDia.merge(d, segDia, Long::sum);
                } else if (d.atStartOfDay().isAfter(t.getFin() != null ? t.getFin() : ahora)) {
                    break;
                }
            }
            mt_Tarea tarea = t.getTarea();
            mt_Categoria c = tarea.getCategoria();
            Long catId = c != null ? c.getId() : 0L;
            nombres.putIfAbsent(catId, c != null ? c.getNombre() : SIN_CATEGORIA);
            porCategoria.computeIfAbsent(catId, k -> new long[1])[0] += seg;
            categoriasTrabajador.computeIfAbsent(t.getUsuario().getId(), k -> new LinkedHashMap<>())
                    .computeIfAbsent(catId, k -> new long[1])[0] += seg;
            titulos.put(tarea.getId(), tarea.getTitulo());
            Cliente cliente = tarea.getClienteRelacionado();
            TareaPotencialService.Identidad potencial = cliente == null ? identidades.get(tarea.getId()) : null;
            dedicado.merge(new Dedicado(c != null ? c.getNombre() : SIN_CATEGORIA,
                    tarea.getSubcategoria() != null ? tarea.getSubcategoria().getNombre() : "Sin subcategoría",
                    cliente != null ? cliente.getId() : null,
                    cliente != null ? cliente.getNombre() : potencial != null ? potencial.nombre() : tarea.getClientePotencialNombre(),
                    potencial != null ? potencial.cif() : null,
                    t.getUsuario().getId(), t.getUsuario().getNombre()), seg, Long::sum);

            LocalDateTime desdeT = t.getInicio().isAfter(ini) ? t.getInicio() : ini;
            LocalDateTime finT = t.getFin() != null ? t.getFin() : TareaTiempoService.limiteCierre(t);
            if (finT.isAfter(ahora)) {
                finT = ahora;
            }
            if (finT.isAfter(fin)) {
                finT = fin;
            }
            for (LocalDateTime p = desdeT; p.isBefore(finT); ) {
                LocalDateTime sigHora = p.truncatedTo(ChronoUnit.HOURS).plusHours(1);
                LocalDateTime hasta2 = sigHora.isBefore(finT) ? sigHora : finT;
                long s = Duration.between(p, hasta2).getSeconds();
                int h = p.getHour();
                porHora[h] += s;
                tareasPorHora.get(h).computeIfAbsent(tarea.getId(), k -> new long[1])[0] += s;
                p = hasta2;
            }
        }

        List<AnalisisTiempoDTO.PorCategoria> categorias = porCategoria.entrySet().stream()
                .map(e -> new AnalisisTiempoDTO.PorCategoria(e.getKey() == 0L ? null : e.getKey(), nombres.get(e.getKey()), e.getValue()[0]))
                .sorted(Comparator.comparingLong(AnalisisTiempoDTO.PorCategoria::getSegundos).reversed())
                .toList();

        List<AnalisisTiempoDTO.Franja> franjas = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            List<AnalisisTiempoDTO.TareaEnFranja> tareas = tareasPorHora.get(h).entrySet().stream()
                    .map(e -> new AnalisisTiempoDTO.TareaEnFranja(e.getKey(), titulos.get(e.getKey()), e.getValue()[0]))
                    .sorted(Comparator.comparingLong(AnalisisTiempoDTO.TareaEnFranja::getSegundos).reversed())
                    .toList();
            franjas.add(new AnalisisTiempoDTO.Franja(h, porHora[h], tareas));
        }

        List<AnalisisTiempoDTO.PorDia> dias = new ArrayList<>();
        for (LocalDate d = desde; !d.isAfter(hasta); d = d.plusDays(1)) {
            dias.add(new AnalisisTiempoDTO.PorDia(d, porDia.getOrDefault(d, 0L)));
        }
        List<AnalisisTiempoDTO.PorTrabajador> trabajadores = porTrabajador.entrySet().stream()
                .map(e -> new AnalisisTiempoDTO.PorTrabajador(e.getKey(), nombresTrabajador.get(e.getKey()), e.getValue()[0],
                        categoriasTrabajador.get(e.getKey()).entrySet().stream()
                                .map(c -> new AnalisisTiempoDTO.PorCategoria(c.getKey() == 0L ? null : c.getKey(), nombres.get(c.getKey()), c.getValue()[0]))
                                .sorted(Comparator.comparingLong(AnalisisTiempoDTO.PorCategoria::getSegundos).reversed())
                                .toList()))
                .sorted(Comparator.comparingLong(AnalisisTiempoDTO.PorTrabajador::getSegundos).reversed())
                .toList();

        List<AnalisisTiempoDTO.Dedicacion> dedicacion = dedicado.entrySet().stream()
                .map(e -> {
                    Dedicado d = e.getKey();
                    return new AnalisisTiempoDTO.Dedicacion(d.categoria(), d.tipo(), d.clienteId(), d.cliente(), d.cif(), d.usuarioId(), d.persona(), e.getValue());
                })
                .toList();

        return new AnalisisTiempoDTO.Analisis(usuarioId, total, categorias, vencidas(usuarioId, ini, fin, ahora), franjas, dias, trabajadores, dedicacion);
    }

    private AnalisisTiempoDTO.Vencidas vencidas(Integer usuarioId, LocalDateTime ini, LocalDateTime fin, LocalDateTime ahora) {
        List<AnalisisTiempoDTO.TareaVencida> pendientes = new ArrayList<>();
        List<mt_Tarea> vencidas = usuarioId != null ? tareaRepository.vencidasDe(usuarioId, ahora) : tareaRepository.vencidasDeTodos(ahora);
        Map<Long, List<mt_TareaTramo>> tramos = vencidas.isEmpty() ? Map.of()
                : tramoRepository.deLasTareas(vencidas.stream().map(mt_Tarea::getId).toList()).stream()
                        .collect(Collectors.groupingBy(tr -> tr.getTarea().getId()));
        for (mt_Tarea t : vencidas) {
            long seg = TareaTiempoService.segundosTotales(tramos.getOrDefault(t.getId(), List.of()), ahora);
            pendientes.add(new AnalisisTiempoDTO.TareaVencida(t.getId(), t.getTitulo(), t.getPrioridad(),
                    t.getFechaVencimiento().toLocalDate(),
                    Math.max(1, ChronoUnit.DAYS.between(t.getFechaVencimiento().toLocalDate(), ahora.toLocalDate())), seg));
        }
        long enPlazo = 0;
        long tarde = 0;
        for (mt_Tarea t : usuarioId != null ? tareaRepository.completadasEntre(usuarioId, ini, fin) : tareaRepository.completadasEntreTodos(ini, fin)) {
            if (t.getFechaVencimiento() != null && t.getFechaFinalizacion() != null
                    && t.getFechaFinalizacion().isAfter(t.getFechaVencimiento())) {
                tarde++;
            } else {
                enPlazo++;
            }
        }
        return new AnalisisTiempoDTO.Vencidas(pendientes, enPlazo, tarde);
    }

    /**
     * Rentabilidad de cada trabajador: sus horas por cliente, el coste de esas horas y la parte del ingreso del cliente que le toca
     * en proporción a las horas que trabajó en él frente a las de todos. Las horas sin cliente solo tienen coste.
     */
    @Transactional(readOnly = true)
    public AnalisisTiempoDTO.RentabilidadTrabajadores rentabilidadTrabajadores(LocalDate desde, LocalDate hasta) {
        LocalDateTime[] rango = rango(desde, hasta);
        LocalDateTime ahora = LocalDateTime.now();
        Map<Integer, List<mt_CosteHora>> costesPorUsuario = new java.util.HashMap<>();
        for (mt_CosteHora ch : costeRepository.findAllByOrderByUsuarioIdAscDesdeDesc()) {
            costesPorUsuario.computeIfAbsent(ch.getUsuarioId(), k -> new ArrayList<>()).add(ch);
        }
        // usuario -> (cliente o 0 sin cliente) -> {segundos, coste, segundosSinCoste}
        Map<Integer, String> nombresTrabajador = new LinkedHashMap<>();
        Map<Integer, Map<Integer, double[]>> porTrabajador = new LinkedHashMap<>();
        Map<Integer, String> nombresCliente = new java.util.HashMap<>();
        Map<Integer, Long> segundosCliente = new java.util.HashMap<>();
        for (mt_TareaTramo t : tramoRepository.solapadosDeTodos(rango[0], rango[1])) {
            long seg = TareaTiempoService.segundosEn(t, rango[0], rango[1], ahora);
            if (seg <= 0) {
                continue;
            }
            Cliente c = t.getTarea().getClienteRelacionado();
            int clave = c == null ? 0 : c.getId();
            if (c != null) {
                nombresCliente.putIfAbsent(c.getId(), c.getNombre());
                segundosCliente.merge(c.getId(), seg, Long::sum);
            }
            Integer uid = t.getUsuario().getId();
            nombresTrabajador.putIfAbsent(uid, t.getUsuario().getNombre());
            double[] fila = porTrabajador.computeIfAbsent(uid, k -> new LinkedHashMap<>())
                    .computeIfAbsent(clave, k -> new double[3]);
            fila[0] += seg;
            LocalDate dia = (t.getInicio().isBefore(rango[0]) ? rango[0] : t.getInicio()).toLocalDate();
            java.math.BigDecimal euros = TareaTiempoCosteService.costeVigente(costesPorUsuario.getOrDefault(uid, List.of()), dia);
            if (euros == null) {
                fila[2] += seg;
            } else {
                fila[1] += euros.doubleValue() * seg / 3600.0;
            }
        }

        Map<Integer, Double> ingresosCliente = new java.util.HashMap<>();
        for (Servicio s : servicioRepository.vigentesEntre(java.sql.Date.valueOf(desde), java.sql.Date.valueOf(hasta))) {
            double parte = ingresoEnRango(s, desde, hasta);
            if (parte > 0) {
                ingresosCliente.merge(s.getCliente().getId(), parte, Double::sum);
            }
        }

        List<AnalisisTiempoDTO.TrabajadorRentabilidad> resultado = new ArrayList<>();
        for (Map.Entry<Integer, Map<Integer, double[]>> e : porTrabajador.entrySet()) {
            List<AnalisisTiempoDTO.ClienteDeTrabajador> clientes = new ArrayList<>();
            long segundos = 0;
            long sinCoste = 0;
            double ingresos = 0;
            double coste = 0;
            for (Map.Entry<Integer, double[]> f : e.getValue().entrySet()) {
                int clienteId = f.getKey();
                double[] v = f.getValue();
                double ingreso = 0;
                if (clienteId != 0) {
                    long total = segundosCliente.getOrDefault(clienteId, 0L);
                    ingreso = total > 0 ? ingresosCliente.getOrDefault(clienteId, 0.0) * v[0] / total : 0;
                }
                segundos += (long) v[0];
                sinCoste += (long) v[2];
                ingresos += ingreso;
                coste += v[1];
                clientes.add(new AnalisisTiempoDTO.ClienteDeTrabajador(clienteId == 0 ? null : clienteId,
                        clienteId == 0 ? "Sin cliente" : nombresCliente.get(clienteId), (long) v[0],
                        redondear(ingreso), redondear(v[1]), (long) v[2]));
            }
            // Más horas primero y la línea sin cliente siempre al final
            clientes.sort(Comparator.comparing((AnalisisTiempoDTO.ClienteDeTrabajador c) -> c.getClienteId() == null)
                    .thenComparing(Comparator.comparingLong(AnalisisTiempoDTO.ClienteDeTrabajador::getSegundos).reversed()));
            resultado.add(new AnalisisTiempoDTO.TrabajadorRentabilidad(e.getKey(), nombresTrabajador.get(e.getKey()), segundos,
                    redondear(ingresos), redondear(coste), sinCoste, clientes));
        }
        resultado.sort(Comparator.comparingLong(AnalisisTiempoDTO.TrabajadorRentabilidad::getSegundos).reversed());
        return new AnalisisTiempoDTO.RentabilidadTrabajadores(resultado);
    }

    private static double redondear(double v) {
        return Math.round(v * 100) / 100.0;
    }

    /** Parte del importe final del servicio que corresponde a los días de [desde, hasta]. */
    static double ingresoEnRango(Servicio s, LocalDate desde, LocalDate hasta) {
        if (s.getFechaInicioServicio() == null || s.getFechaFinServicio() == null) {
            return 0;
        }
        Double importe = s.getImporteFinal() != null ? s.getImporteFinal() : s.getImporte();
        if (importe == null || importe <= 0) {
            return 0;
        }
        LocalDate ini = s.getFechaInicioServicio().toLocalDate();
        LocalDate fin = s.getFechaFinServicio().toLocalDate();
        // Compatibilidad histórica: NULL, año 1 y año 1900 son «sin baja»
        if (s.getFechaBaja() != null) {
            LocalDate baja = s.getFechaBaja().toLocalDate();
            if (baja.getYear() > 1900 && baja.isBefore(fin)) {
                fin = baja;
            }
        }
        long diasServicio = ChronoUnit.DAYS.between(ini, fin) + 1;
        if (diasServicio <= 0) {
            return 0;
        }
        LocalDate a = ini.isAfter(desde) ? ini : desde;
        LocalDate b = fin.isBefore(hasta) ? fin : hasta;
        long diasEnRango = ChronoUnit.DAYS.between(a, b) + 1;
        return diasEnRango <= 0 ? 0 : importe * diasEnRango / diasServicio;
    }

    private static LocalDateTime[] rango(LocalDate desde, LocalDate hasta) {
        if (desde == null || hasta == null || hasta.isBefore(desde)) {
            throw new IllegalArgumentException("El rango de fechas no es válido");
        }
        if (ChronoUnit.DAYS.between(desde, hasta) > MAX_DIAS) {
            throw new IllegalArgumentException("El rango no puede superar " + MAX_DIAS + " días");
        }
        return new LocalDateTime[]{desde.atStartOfDay(), hasta.plusDays(1).atStartOfDay()};
    }
}
