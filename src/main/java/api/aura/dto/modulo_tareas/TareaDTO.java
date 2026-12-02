package api.aura.dto.modulo_tareas;

import lombok.*;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TareaDTO {
    private Long id;
    private String titulo;
    private String descripcion;
    private Integer prioridad;
    private Boolean notificar;
    private Boolean enviarCorreo;
    private String repetir;
    private LocalDateTime fechaInicio;
    private LocalDateTime fechaVencimiento;
    private LocalDateTime fechaFinalizacion;
    private LocalDateTime fechaCreacion;
    private LocalDateTime fechaActualizacion;
    private Long estadoId;
    private String estadoNombre;
    private String estadoColor;
    private Boolean estadoFinal;
    private Boolean estadoBloqueo;
    private Integer usuarioAsignadoId;
    private String usuarioAsignadoNombre;
    private Integer usuarioCreadorId;
    /** Solo en peticiones: quién crea o edita la tarea (para no notificarle sus propios cambios). */
    private Integer usuarioAccionId;
    private String usuarioCreadorNombre;
    private Integer nivelAccesoCreador;
    private Integer clienteRelacionadoId;
    private String clienteRelacionadoNombre;
    private String clientePotencialNombre;
    private String cups;
    /** Proyecto del Planificador del que viene la tarea; null en las tareas normales. */
    private String proyectoId;
    private String proyectoNombre;
    /** Con valor, la tarea es la copia de una del Planificador: sus datos de proyecto no se editan aquí. */
    private String tareaProyectoId;
    private Long categoriaId;
    private String categoriaNombre;
    private Long subcategoriaId;
    private String subcategoriaNombre;
    private String subcategoriaCodigo;
    /**
     * Workmeter: tipo de trabajo de su subcategoría dentro de su categoría (GENERAL o EVENTUAL). Con GENERAL es trabajo repetitivo:
     * una actividad que nunca se completa. Solo con workmeter.activo; si no, null.
     */
    private String tipoSubcategoria;
    private Boolean vencida;
    private Boolean fijada;
    private List<ComentarioDTO> comentarios;
    private Long duracionActivaSegundos;
    /** Workmeter: segundos trabajados con el cronómetro (suma de sus tramos). Solo con workmeter.activo; si no, null. */
    private Long tiempoCronometroSegundos;
    /** Workmeter: hay un cronómetro corriendo en esta tarea. Solo con workmeter.activo; si no, null. */
    private Boolean cronometroActivo;
    private Long duracionTotalSegundos;
    private Long tiempoBloqueadoSegundos;
    private Integer totalBloqueos;
    private LocalDateTime fechaInicioProgreso;
    private String motivoBloqueo;
    private LocalDateTime fechaBloqueo;
    private Integer usuarioBloqueoId;
    private String usuarioBloqueoNombre;
}
