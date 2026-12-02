package api.aura.service.modulo_planificador.intranet;

import api.aura.entity.modulo_planificador.pl_Proyecto;
import api.aura.entity.modulo_planificador.pl_TareaProyecto;
import api.aura.service.modulo_tareas.TareaEspejoService.Datos;
import api.aura.service.modulo_tareas.TareaEspejoService.Situacion;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** De una tarea del proyecto a lo que tiene que tener su copia en la gestión de tareas (sin tocar la base de datos). */
public final class EspejoMapeo {

    /** Categoría de la gestión de tareas de todas las tareas de proyecto: la plantilla es la de una instalación fotovoltaica. */
    public static final String CATEGORIA = "FV";
    /** Subcategoría de las tareas de facturar un pago del contrato. */
    public static final String SUBCATEGORIA_FACTURAR = "FACT";
    /** Subcategoría de Fotovoltaicas de cada fase de la plantilla; la fase 7 (cierre económico) no tiene. */
    static final Map<Integer, String> SUBCATEGORIA_POR_FASE = Map.of(1, "EST_ENC", 2, "PRES_CTO", 3, "PROY", 4, "COT_PROV", 5, "DIR_OBRA", 6, "LEGAL");

    private static final Pattern FASE = Pattern.compile("^\\s*fase\\s*(\\d+)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final LocalTime FIN_DE_DIA = LocalTime.of(23, 59);
    private static final LocalTime MEDIODIA = LocalTime.NOON;

    private EspejoMapeo() {
    }

    /** «Proyecto: tarea»: así la tarea se entiende en cualquier lista (tareas, tiempos) sin saber de qué proyecto es. */
    public static String titulo(String proyecto, String tarea) {
        return proyecto + ": " + tarea;
    }

    /** La fase delante de la descripción de la tarea. */
    public static String descripcion(pl_TareaProyecto t) {
        String fase = t.getFase() == null ? "" : t.getFase().strip();
        String descripcion = t.getDescripcion() == null ? "" : t.getDescripcion();
        if (fase.isEmpty()) {
            return descripcion;
        }
        return descripcion.isBlank() ? fase : fase + "\n\n" + descripcion;
    }

    /**
     * Subcategoría de Fotovoltaicas: la facturación de un pago, la que fija la plantilla en el paso o, si no, la de su fase.
     * Sin ninguna de las tres (fase 7 o una fase que no es de la plantilla), ninguna.
     */
    public static String subcategoria(pl_TareaProyecto t) {
        if (t.getEtapaPago() != null) {
            return SUBCATEGORIA_FACTURAR;
        }
        if (t.getSubcategoria() != null && !t.getSubcategoria().isBlank()) {
            return t.getSubcategoria().strip();
        }
        Matcher m = FASE.matcher(t.getFase() == null ? "" : t.getFase());
        return m.find() ? SUBCATEGORIA_POR_FASE.get(Integer.parseInt(m.group(1))) : null;
    }

    /** Pausada no tiene equivalente en la gestión de tareas: es una tarea que no se está trabajando, o sea, pendiente. */
    public static Situacion situacion(String estado) {
        if (estado == null) {
            return Situacion.PENDIENTE;
        }
        return switch (estado) {
            case "doing" -> Situacion.EN_CURSO;
            case "blocked" -> Situacion.BLOQUEADA;
            case "done" -> Situacion.HECHA;
            default -> Situacion.PENDIENTE;
        };
    }

    public static LocalDateTime inicio(LocalDate fecha) {
        return fecha == null ? null : fecha.atStartOfDay();
    }

    public static LocalDateTime vencimiento(LocalDate fecha) {
        return fecha == null ? null : fecha.atTime(FIN_DE_DIA);
    }

    /** El día en que se terminó (a mediodía); solo si la tarea está hecha. */
    public static LocalDateTime finalizacion(pl_TareaProyecto t) {
        return "done".equals(t.getEstado()) && t.getCompletadaEl() != null ? t.getCompletadaEl().atTime(MEDIODIA) : null;
    }

    /** El motivo del bloqueo que escribió quien la bloqueó (el motivo o, si no, la nota); vacío si no hay. */
    public static String motivo(pl_TareaProyecto t) {
        if (t.getMotivoEstado() != null && !t.getMotivoEstado().isBlank()) {
            return t.getMotivoEstado().strip();
        }
        return t.getNotaEstado() == null ? "" : t.getNotaEstado().strip();
    }

    /** Cliente de un proyecto: el id en la intranet (si es un cliente existente) y su nombre. */
    public record ClienteProyecto(Integer id, String nombre) {
        static final ClienteProyecto NINGUNO = new ClienteProyecto(null, null);
    }

    public static Datos datos(pl_Proyecto proyecto, pl_TareaProyecto t, ClienteProyecto cliente, Integer asignadoId, Integer creadorId) {
        return new Datos(t.getId(), titulo(proyecto.getNombre(), t.getNombre()), descripcion(t), inicio(t.getInicio()), vencimiento(t.getFin()),
                situacion(t.getEstado()), motivo(t), finalizacion(t), CATEGORIA, subcategoria(t),
                cliente.id(), cliente.nombre(), asignadoId, creadorId);
    }
}
