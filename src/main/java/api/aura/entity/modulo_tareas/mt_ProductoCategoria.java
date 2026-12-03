package api.aura.entity.modulo_tareas;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;

/**
 * Qué categoría de tareas abre un servicio contratado según su producto: sus subcategorías repetitivas se crean como tareas del cliente.
 * Un producto sin fila no crea ninguna. Tabla propia del Workmeter.
 */
@Entity
@Table(name = "modulotareas_producto_categoria")
@IdClass(mt_ProductoCategoria.Clave.class)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class mt_ProductoCategoria {

    @Id
    @Column(name = "producto_id")
    private Integer productoId;

    @Id
    @Column(name = "categoria_id")
    private Long categoriaId;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class Clave implements Serializable {
        private Integer productoId;
        private Long categoriaId;
    }
}
