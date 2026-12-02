package api.aura.entity.modulo_tareas;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Registro de un ajuste manual del tiempo de un usuario: quién lo hizo, qué cambió y por qué. */
@Entity
@Table(name = "modulotareas_tramos_ajustes")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class mt_TareaAjuste {

    /** Minutos pasados de una tarea a otra el mismo día. */
    public static final String REDISTRIBUIR = "REDISTRIBUIR";
    /** Tiempo añadido a mano a una tarea. */
    public static final String ANADIR = "ANADIR";
    /** Deshacer un tiempo añadido a mano. */
    public static final String QUITAR_ANADIDO = "QUITAR_ANADIDO";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Dueño del tiempo. */
    @Column(name = "usuario_id", nullable = false)
    private Integer usuarioId;

    /** Administrador que hizo el ajuste. */
    @Column(name = "autor_id", nullable = false)
    private Integer autorId;

    @Column(nullable = false)
    private LocalDate dia;

    @Column(nullable = false, length = 20)
    private String tipo;

    @Column(name = "tarea_origen_id")
    private Long tareaOrigenId;

    @Column(name = "tarea_destino_id")
    private Long tareaDestinoId;

    private LocalDateTime inicio;

    private LocalDateTime fin;

    @Column(nullable = false)
    private long segundos;

    @Column(length = 250)
    private String motivo;

    @Column(name = "creado_el", nullable = false)
    private LocalDateTime creadoEl;
}
