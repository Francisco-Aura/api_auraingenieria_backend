package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.PresupuestoTiempoDTO;
import api.aura.entity.Cliente;
import api.aura.entity.Servicio;
import api.aura.entity.modulo_tareas.mt_Categoria;
import api.aura.entity.modulo_tareas.mt_CosteHora;
import api.aura.entity.modulo_tareas.mt_SubCategoria;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaTramo;
import api.aura.entity.tablas_maestras.TBProductos;
import api.aura.repository.ServicioRepository;
import api.aura.repository.modulo_tareas.mt_CategoriaRepository;
import api.aura.repository.modulo_tareas.mt_CosteHoraRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import api.aura.repository.tablas_maestras.TBProductosRepository;
import api.aura.service.modulo_registro_horario.CalendarioFestivos;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Presupuesto anual de horas por cliente y grupo de tareas (Gestión Energética, Telemedida, Fotovoltaicas...) y cuota
 * laborable de cada trabajador. El presupuesto sale de la tarifa que paga el cliente por sus servicios; el producto del servicio
 * decide el grupo, porque las subcategorías de una categoría son sus productos. Todas las subcategorías cuentan igual. Como el
 * trabajador cuesta lo mismo esté o no de vacaciones, las ausencias no se descuentan; sí los fines de semana y los festivos.
 */
@Service
@RequiredArgsConstructor
public class TareaTiempoPresupuestoService {

    static final double HORAS_SEMANA_VERANO = 35;
    static final double HORAS_SEMANA_INVIERNO = 41;
    private static final MonthDay VERANO_DESDE = MonthDay.of(7, 1);
    private static final MonthDay VERANO_HASTA = MonthDay.of(9, 15);
    /** A partir de este porcentaje de lo devengado (o de la cuota) se avisa de que va justo. */
    static final double AJUSTADO = 0.9;
    /** Por debajo de esta parte de la jornada registrada se considera que el trabajador registra poco. */
    static final double REGISTRO_MINIMO = 0.8;
    private static final long SIN_CLASIFICAR_ID = 0L;
    private static final String SIN_CLASIFICAR = "Sin clasificar";

    private final mt_TareaTramoRepository tramoRepository;
    private final ServicioRepository servicioRepository;
    private final mt_CosteHoraRepository costeRepository;
    private final mt_CategoriaRepository categoriaRepository;
    private final TBProductosRepository productosRepository;
    private final api.aura.repository.modulo_planificador.pl_ProyectoRepository proyectoRepository;

    /** Cliente y grupo; con {@code proyectoId} (y sin cliente) es la fila de un proyecto del Planificador sin cliente de la intranet. */
    private record Clave(Integer clienteId, long categoriaId, String proyectoId) {
    }

    private static String nombreProyecto(mt_Tarea tarea) {
        String n = tarea.getProyectoNombre();
        return n == null || n.isBlank() ? "Proyecto sin nombre" : n;
    }

    private static final class Fila {
        String nombre;
        double presupuesto;
        double devengado;
        double coste;
        long segundos;
        long segundosSinCoste;
    }

    private static final class FilaTrabajador {
        String nombre;
        long segundosAnio;
        long segundosSemana;
        long segundosMes;
    }

    /** Lo que ve quien no es administrador: su propia jornada, sin clientes (tarifas y costes) ni las horas de los demás. */
    public static PresupuestoTiempoDTO.Presupuesto soloTrabajador(PresupuestoTiempoDTO.Presupuesto completo, Integer usuarioId) {
        List<PresupuestoTiempoDTO.Trabajador> propio = completo.getTrabajadores().stream()
                .filter(t -> t.getUsuarioId().equals(usuarioId))
                .collect(java.util.stream.Collectors.toList());
        return new PresupuestoTiempoDTO.Presupuesto(completo.getAnio(), completo.getHoy(), completo.getHorasLaborablesAnio(),
                completo.getHorasLaborablesHastaHoy(), completo.getDiasLaborablesRestantes(), List.of(), propio);
    }

    @Transactional(readOnly = true)
    public PresupuestoTiempoDTO.Presupuesto calcular(Integer anioPedido) {
        LocalDate hoyReal = LocalDate.now();
        int anio = anioPedido != null ? anioPedido : hoyReal.getYear();
        LocalDate ini = LocalDate.of(anio, 1, 1);
        LocalDate fin = LocalDate.of(anio, 12, 31);
        LocalDate hoy = hoyReal.isBefore(ini) ? ini.minusDays(1) : hoyReal.isAfter(fin) ? fin : hoyReal;
        LocalDateTime ahora = LocalDateTime.now();
        Set<LocalDate> festivos = CalendarioFestivos.festivosDelAnio(anio);

        double capacidadAnio = horasLaborables(ini, fin, festivos);
        double capacidadHoy = horasLaborables(ini, hoy, festivos);
        long diasHoy = diasLaborables(ini, hoy, festivos);
        long diasRestantes = diasLaborables(hoy.plusDays(1), fin, festivos);

        Map<Long, String> nombreCategoria = new HashMap<>();
        Map<String, Set<Long>> categoriasPorNombre = new HashMap<>();
        Map<String, Set<Long>> categoriasPorSubcategoria = new HashMap<>();
        for (mt_Categoria c : categoriaRepository.findAll()) {
            nombreCategoria.put(c.getId(), c.getNombre());
            categoriasPorNombre.computeIfAbsent(normalizar(c.getNombre()), k -> new HashSet<>()).add(c.getId());
            for (mt_SubCategoria s : c.getSubcategorias()) {
                categoriasPorSubcategoria.computeIfAbsent(normalizar(s.getNombre()), k -> new HashSet<>()).add(c.getId());
            }
        }
        Map<Integer, String> productos = new HashMap<>();
        for (TBProductos p : productosRepository.findAll()) {
            productos.put(p.getId(), normalizar(p.getNombre()));
        }

        Map<Clave, Fila> filas = new LinkedHashMap<>();
        for (Servicio s : servicioRepository.vigentesEntre(java.sql.Date.valueOf(ini), java.sql.Date.valueOf(fin))) {
            double anual = TareaTiempoAnalisisService.ingresoEnRango(s, ini, fin);
            if (anual <= 0) {
                continue;
            }
            long categoria = categoriaDeServicio(productos.get(s.getIdProducto()), categoriasPorNombre, categoriasPorSubcategoria);
            Cliente c = s.getCliente();
            Fila f = filas.computeIfAbsent(new Clave(c.getId(), categoria, null), k -> new Fila());
            f.nombre = c.getNombre();
            f.presupuesto += anual;
            f.devengado += hoy.isBefore(ini) ? 0 : TareaTiempoAnalisisService.ingresoEnRango(s, ini, hoy);
        }

        Map<Integer, List<mt_CosteHora>> costesPorUsuario = new HashMap<>();
        for (mt_CosteHora ch : costeRepository.findAllByOrderByUsuarioIdAscDesdeDesc()) {
            costesPorUsuario.computeIfAbsent(ch.getUsuarioId(), k -> new ArrayList<>()).add(ch);
        }

        Set<String> proyectosContados = new HashSet<>();
        Map<String, Double> importesProyecto = new HashMap<>();
        Map<Integer, FilaTrabajador> trabajadores = new LinkedHashMap<>();
        LocalDateTime desdeAnio = ini.atStartOfDay();
        LocalDateTime hastaHoy = hoy.plusDays(1).atStartOfDay();
        LocalDateTime lunes = hoy.with(DayOfWeek.MONDAY).atStartOfDay();
        LocalDateTime mesInicio = hoy.withDayOfMonth(1).atStartOfDay();
        LocalDateTime hoyInicio = hoy.atStartOfDay();
        if (!hoy.isBefore(ini)) {
            for (mt_TareaTramo t : tramoRepository.solapadosDeTodos(desdeAnio, hastaHoy)) {
                long seg = TareaTiempoService.segundosEn(t, desdeAnio, hastaHoy, ahora);
                if (seg <= 0) {
                    continue;
                }
                FilaTrabajador w = trabajadores.computeIfAbsent(t.getUsuario().getId(), k -> new FilaTrabajador());
                w.nombre = t.getUsuario().getNombre();
                w.segundosAnio += seg;
                w.segundosSemana += Math.max(0, TareaTiempoService.segundosEn(t, lunes, hoyInicio, ahora));
                w.segundosMes += Math.max(0, TareaTiempoService.segundosEn(t, mesInicio, hoyInicio, ahora));

                mt_Tarea tarea = t.getTarea();
                Cliente c = tarea.getClienteRelacionado();
                String proyectoId = tarea.getProyectoId();
                // Una tarea de proyecto sin cliente de la intranet (el proyecto no viene de una propuesta con cliente) tiene su propia fila
                boolean propia = c == null && proyectoId != null;
                if (c == null && !propia) {
                    continue;
                }
                long categoria = tarea.getCategoria() != null ? tarea.getCategoria().getId() : SIN_CLASIFICAR_ID;
                Clave clave = propia ? new Clave(null, categoria, proyectoId) : new Clave(c.getId(), categoria, null);
                Fila f = filas.computeIfAbsent(clave, k -> new Fila());
                f.nombre = propia ? nombreProyecto(tarea) : c.getNombre();
                f.segundos += seg;
                // Un proyecto del Planificador no tiene tarifa anual: su importe de contrato es lo que paga el cliente, y cuenta una vez
                if (proyectoId != null && proyectosContados.add(clave + "|" + proyectoId)) {
                    double importe = importesProyecto.computeIfAbsent(proyectoId,
                            id -> proyectoRepository.findById(id).filter(p -> p.getEliminadoEl() == null)
                                    .map(p -> importeVigente(p.getLineaBase(), p.getCambios())).orElse(0.0));
                    f.presupuesto += importe;
                    f.devengado += importe;
                }
                LocalDate dia = (t.getInicio().isBefore(desdeAnio) ? desdeAnio : t.getInicio()).toLocalDate();
                java.math.BigDecimal euros = TareaTiempoCosteService.costeVigente(
                        costesPorUsuario.getOrDefault(t.getUsuario().getId(), List.of()), dia);
                if (euros == null) {
                    f.segundosSinCoste += seg;
                } else {
                    f.coste += euros.doubleValue() * seg / 3600.0;
                }
            }
        }

        Double costePlantilla = costeMedioPlantilla(costesPorUsuario, hoy);
        List<PresupuestoTiempoDTO.ClienteGrupo> clientes = new ArrayList<>();
        for (Map.Entry<Clave, Fila> e : filas.entrySet()) {
            Fila f = e.getValue();
            long categoria = e.getKey().categoriaId();
            String grupo = categoria == SIN_CLASIFICAR_ID ? SIN_CLASIFICAR : nombreCategoria.getOrDefault(categoria, SIN_CLASIFICAR);
            clientes.add(clienteGrupo(e.getKey().clienteId(), f, categoria, grupo, costePlantilla, diasRestantes, diasHoy));
        }
        clientes.sort(Comparator.comparing(PresupuestoTiempoDTO.ClienteGrupo::getPorcentaje,
                Comparator.nullsLast(Comparator.reverseOrder())));

        // Semana y mes en curso, solo con días cerrados: hoy no cuenta porque aún no ha terminado
        LocalDate ayer = hoy.minusDays(1);
        double cuotaSemana = horasLaborables(hoy.with(DayOfWeek.MONDAY), ayer, festivos);
        double cuotaMes = horasLaborables(hoy.withDayOfMonth(1), ayer, festivos);
        List<PresupuestoTiempoDTO.Trabajador> personas = new ArrayList<>();
        for (Map.Entry<Integer, FilaTrabajador> e : trabajadores.entrySet()) {
            FilaTrabajador w = e.getValue();
            double porcentaje = capacidadHoy > 0 ? w.segundosAnio / 3600.0 / capacidadHoy : 0;
            Double porcentajeSemana = cuotaSemana > 0 ? w.segundosSemana / 3600.0 / cuotaSemana : null;
            Double porcentajeMes = cuotaMes > 0 ? w.segundosMes / 3600.0 / cuotaMes : null;
            personas.add(new PresupuestoTiempoDTO.Trabajador(e.getKey(), w.nombre, w.segundosAnio, capacidadHoy, capacidadAnio,
                    porcentaje, w.segundosSemana, cuotaSemana, porcentajeSemana, estadoRegistro(porcentajeSemana),
                    w.segundosMes, cuotaMes, porcentajeMes, estadoRegistro(porcentajeMes)));
        }
        // Primero quien menos registra este mes
        personas.sort(Comparator.comparing(PresupuestoTiempoDTO.Trabajador::getPorcentajeMes,
                Comparator.nullsLast(Comparator.naturalOrder())));

        return new PresupuestoTiempoDTO.Presupuesto(anio, hoy, capacidadAnio, capacidadHoy, diasRestantes, clientes, personas);
    }

    private static PresupuestoTiempoDTO.ClienteGrupo clienteGrupo(Integer clienteId, Fila f, long categoria, String grupo,
                                                                   Double costePlantilla, long diasRestantes, long diasHoy) {
        long segundosConCoste = f.segundos - f.segundosSinCoste;
        Double costeHora = segundosConCoste > 0 && f.coste > 0 ? f.coste / (segundosConCoste / 3600.0) : costePlantilla;
        Double horasPresupuesto = costeHora != null && costeHora > 0 ? f.presupuesto / costeHora : null;
        Double horasRestantes = costeHora != null && costeHora > 0 ? Math.max(0, f.presupuesto - f.coste) / costeHora : null;
        Double porcentaje = f.devengado > 0 ? f.coste / f.devengado : null;
        Double proyeccion = porcentaje != null ? porcentaje * f.presupuesto : null;
        String estado = porcentaje != null ? estado(porcentaje) : (f.coste > 0 || f.segundos > 0 ? "SIN_PRESUPUESTO" : "OK");
        Double dia = horasRestantes != null && diasRestantes > 0 ? horasRestantes / diasRestantes : null;
        double horasDiaActual = diasHoy > 0 ? f.segundos / 3600.0 / diasHoy : 0;
        return new PresupuestoTiempoDTO.ClienteGrupo(clienteId, f.nombre, categoria == SIN_CLASIFICAR_ID ? null : categoria, grupo,
                redondear(f.presupuesto), redondear(f.devengado), redondear(f.coste), f.segundos, f.segundosSinCoste,
                costeHora == null ? null : redondear(costeHora), horasPresupuesto == null ? null : redondear(horasPresupuesto),
                horasRestantes == null ? null : redondear(horasRestantes), porcentaje,
                proyeccion == null ? null : redondear(proyeccion), estado,
                dia == null ? null : redondear(dia), dia == null ? null : redondear(dia * 5), redondear(horasDiaActual));
    }

    /** Categoría de un servicio según su producto: el nombre de una categoría o de una subcategoría. Null si no hay una única. */
    static long categoriaDeServicio(String producto, Map<String, Set<Long>> porNombre, Map<String, Set<Long>> porSubcategoria) {
        if (producto == null || producto.isEmpty()) {
            return SIN_CLASIFICAR_ID;
        }
        Set<Long> ids = porNombre.get(producto);
        if (ids == null || ids.size() != 1) {
            ids = porSubcategoria.get(producto);
        }
        return ids != null && ids.size() == 1 ? ids.iterator().next() : SIN_CLASIFICAR_ID;
    }

    /** Importe del contrato de un proyecto con sus cambios aplicados: el importe inicial más el impacto de cada cambio. */
    static double importeVigente(Map<String, Object> lineaBase, List<Map<String, Object>> cambios) {
        double total = numero(lineaBase == null ? null : lineaBase.get("importe_total"));
        if (cambios != null) {
            for (Map<String, Object> cambio : cambios) {
                total += numero(cambio.get("impact"));
            }
        }
        return Math.max(0, total);
    }

    private static double numero(Object v) {
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return v == null || v.toString().isBlank() ? 0 : Double.parseDouble(v.toString().trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Double costeMedioPlantilla(Map<Integer, List<mt_CosteHora>> costes, LocalDate dia) {
        double suma = 0;
        int n = 0;
        for (List<mt_CosteHora> lista : costes.values()) {
            java.math.BigDecimal v = TareaTiempoCosteService.costeVigente(lista, dia);
            if (v != null && v.signum() > 0) {
                suma += v.doubleValue();
                n++;
            }
        }
        return n == 0 ? null : suma / n;
    }

    static String normalizar(String texto) {
        if (texto == null) {
            return null;
        }
        return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase().trim().replaceAll("\\s+", " ");
    }

    /** En verano (del 1 de julio al 15 de septiembre) la jornada es de 35 horas semanales; el resto del año, de 41. */
    static boolean verano(LocalDate d) {
        MonthDay m = MonthDay.from(d);
        return !m.isBefore(VERANO_DESDE) && !m.isAfter(VERANO_HASTA);
    }

    static double horasSemana(LocalDate d) {
        return verano(d) ? HORAS_SEMANA_VERANO : HORAS_SEMANA_INVIERNO;
    }

    static double horasDia(LocalDate d) {
        return horasSemana(d) / 5;
    }

    static boolean laborable(LocalDate d, Set<LocalDate> festivos) {
        DayOfWeek w = d.getDayOfWeek();
        return w != DayOfWeek.SATURDAY && w != DayOfWeek.SUNDAY && !festivos.contains(d);
    }

    /** Horas de jornada de los días laborables entre dos fechas inclusivas. */
    static double horasLaborables(LocalDate desde, LocalDate hasta, Set<LocalDate> festivos) {
        double horas = 0;
        for (LocalDate d = desde; !d.isAfter(hasta); d = d.plusDays(1)) {
            if (laborable(d, festivos)) {
                horas += horasDia(d);
            }
        }
        return horas;
    }

    static long diasLaborables(LocalDate desde, LocalDate hasta, Set<LocalDate> festivos) {
        long dias = 0;
        for (LocalDate d = desde; !d.isAfter(hasta); d = d.plusDays(1)) {
            if (laborable(d, festivos)) {
                dias++;
            }
        }
        return dias;
    }

    static String estado(double porcentaje) {
        return porcentaje > 1.0 ? "EXCEDE" : porcentaje >= AJUSTADO ? "AJUSTADO" : "OK";
    }

    /** Cobertura de la jornada registrada: por debajo de {@link #REGISTRO_MINIMO} se avisa de que registra poco. */
    static String estadoRegistro(Double cobertura) {
        return cobertura == null ? "SIN_DATOS" : cobertura > 1.0 ? "EXCEDE" : cobertura < REGISTRO_MINIMO ? "POCO" : "COMPLETO";
    }

    private static double redondear(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
