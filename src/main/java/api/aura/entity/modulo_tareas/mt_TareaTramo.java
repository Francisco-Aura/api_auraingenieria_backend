package api.aura.entity.modulo_tareas;

import api.aura.entity.Usuario;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** Periodo en el que un usuario trabaja en una tarea. Sin {@code fin} es el que está corriendo. */
@Entity
@Table(name = "modulotareas_tramos_tiempo")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class mt_TareaTramo {

    /** Motivos de cierre. */
    public static final String CIERRE_MANUAL = "MANUAL";
    public static final String CIERRE_CAMBIO_TAREA = "CAMBIO_TAREA";
    public static final String CIERRE_COMPLETADA = "COMPLETADA";
    public static final String CIERRE_CADUCADO = "CADUCADO";
    /** Pausa automática del Workmeter de escritorio: el fin es el momento en que dejó de haber actividad. */
    public static final String CIERRE_INACTIVIDAD = "INACTIVIDAD";
    /** Respuestas del usuario al volver de una inactividad: trabajando y en llamada suman el tiempo; baño no. */
    public static final String CIERRE_INACT_TRABAJO = "INACT_TRABAJO";
    public static final String CIERRE_INACT_LLAMADA = "INACT_LLAMADA";
    public static final String CIERRE_INACT_BANO = "INACT_BANO";
    /** Llamada que la persona registró cuando ya había terminado: el tiempo de esos minutos pasa a las llamadas. */
    public static final String CIERRE_LLAMADA = "LLAMADA";
    /** Tramo modificado o creado al pasar minutos de una tarea a otra (un administrador). */
    public static final String CIERRE_AJUSTE = "AJUSTE";
    /** Tiempo añadido a mano por un administrador: el único que se puede quitar. */
    public static final String CIERRE_ANADIDO = "ANADIDO";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tarea_id", nullable = false)
    private mt_Tarea tarea;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    @Column(nullable = false)
    private LocalDateTime inicio;

    private LocalDateTime fin;

    @Column(length = 20)
    private String cierre;
}
