package api.aura.entity.modulo_tareas;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Cambio de su tiempo que pide un usuario. El tipo es el del ajuste que se aplica si un administrador lo aprueba. */
@Entity
@Table(name = "modulotareas_tramos_solicitudes")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class mt_TareaSolicitud {

    public static final String PENDIENTE = "PENDIENTE";
    public static final String APROBADA = "APROBADA";
    public static final String RECHAZADA = "RECHAZADA";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Quién la pide: siempre el dueño del tiempo. */
    @Column(name = "usuario_id", nullable = false)
    private Integer usuarioId;

    @Column(nullable = false)
    private LocalDate dia;

    /** {@link mt_TareaAjuste#REDISTRIBUIR}, {@link mt_TareaAjuste#ANADIR} o {@link mt_TareaAjuste#QUITAR_ANADIDO}. */
    @Column(nullable = false, length = 20)
    private String tipo;

    @Column(name = "tarea_origen_id")
    private Long tareaOrigenId;

    @Column(name = "tarea_destino_id")
    private Long tareaDestinoId;

    /** El tramo añadido que se pide quitar. */
    @Column(name = "tramo_id")
    private Long tramoId;

    /** En REDISTRIBUIR con tramo: true si los minutos salen de su principio; si no, del final. */
    @Column(name = "desde_inicio")
    private Boolean desdeInicio;

    private LocalDateTime inicio;

    private LocalDateTime fin;

    @Column(nullable = false)
    private long segundos;

    @Column(length = 250)
    private String motivo;

    @Column(nullable = false, length = 12)
    private String estado;

    @Column(name = "creada_el", nullable = false)
    private LocalDateTime creadaEl;

    @Column(name = "resuelta_por")
    private Integer resueltaPor;

    @Column(name = "resuelta_el")
    private LocalDateTime resueltaEl;

    /** Lo que contesta el administrador al rechazarla. */
    @Column(length = 250)
    private String respuesta;
}
