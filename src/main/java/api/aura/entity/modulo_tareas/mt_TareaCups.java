package api.aura.entity.modulo_tareas;

import api.aura.entity.Usuario;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Un CUPS que se ha mirado trabajando en una tarea: constancia de qué se hizo, sin medir tiempo por CUPS. Un mismo CUPS en la misma
 * tarea, por la misma persona y el mismo día cuenta una sola vez.
 */
@Entity
@Table(name = "modulotareas_tarea_cups",
        uniqueConstraints = @UniqueConstraint(name = "uq_tarea_cups_dia", columnNames = {"tarea_id", "cups", "usuario_id", "fecha"}))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class mt_TareaCups {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tarea_id", nullable = false)
    private mt_Tarea tarea;

    @Column(nullable = false, length = 100)
    private String cups;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    @Column(nullable = false)
    private LocalDate fecha;

    @Column(name = "creado_el", nullable = false)
    private LocalDateTime creadoEl;
}
