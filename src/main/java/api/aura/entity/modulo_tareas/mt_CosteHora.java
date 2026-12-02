package api.aura.entity.modulo_tareas;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Coste por hora de un trabajador a partir de una fecha. Vale hasta que otra fila posterior del mismo usuario lo sustituya. */
@Entity
@Table(name = "modulotareas_coste_hora")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class mt_CosteHora {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "usuario_id", nullable = false)
    private Integer usuarioId;

    @Column(nullable = false)
    private LocalDate desde;

    @Column(name = "euros_hora", nullable = false, precision = 8, scale = 2)
    private BigDecimal eurosHora;

    /** Administrador que lo registró. */
    @Column(name = "autor_id", nullable = false)
    private Integer autorId;

    @Column(name = "creado_el", nullable = false)
    private LocalDateTime creadoEl;
}
