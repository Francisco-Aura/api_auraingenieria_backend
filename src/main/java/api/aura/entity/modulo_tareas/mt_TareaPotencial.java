package api.aura.entity.modulo_tareas;

import jakarta.persistence.*;
import lombok.*;

/** CIF del cliente potencial de una tarea. Tabla propia del Workmeter. */
@Entity
@Table(name = "modulotareas_tarea_potencial", indexes = @Index(name = "idx_tarea_potencial_cif", columnList = "cif"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class mt_TareaPotencial {

    @Id
    @Column(name = "tarea_id")
    private Long tareaId;

    @Column(name = "cif", nullable = false, length = 20)
    private String cif;
}
