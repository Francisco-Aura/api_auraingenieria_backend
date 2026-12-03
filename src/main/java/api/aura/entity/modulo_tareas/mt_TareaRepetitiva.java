package api.aura.entity.modulo_tareas;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;

/**
 * Constancia de la tarea repetitiva ya creada para un cliente, categoría y subcategoría: así no se vuelve a crear aunque se le asocie una
 * persona. Si la tarea se elimina, la base borra la fila y se crea de nuevo mientras el cliente tenga el servicio. Tabla propia del Workmeter.
 */
@Entity
@Table(name = "modulotareas_tarea_repetitiva")
@IdClass(mt_TareaRepetitiva.Clave.class)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class mt_TareaRepetitiva {

    @Id
    @Column(name = "cliente_id")
    private Integer clienteId;

    @Id
    @Column(name = "categoria_id")
    private Long categoriaId;

    @Id
    @Column(name = "subcategoria_id")
    private Long subcategoriaId;

    @Column(name = "tarea_id", nullable = false)
    private Long tareaId;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class Clave implements Serializable {
        private Integer clienteId;
        private Long categoriaId;
        private Long subcategoriaId;
    }
}
