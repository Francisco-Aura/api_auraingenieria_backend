package api.aura.entity.modulo_tareas;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;

/**
 * Tipo de trabajo de una subcategoría dentro de una categoría: GENERAL (repetitivo, siempre ocurre: se trabaja con una actividad que no se
 * completa) o EVENTUAL (específico, con principio y fin: una tarea normal). La pareja sin fila es EVENTUAL. Tabla propia del Workmeter.
 */
@Entity
@Table(name = "modulotareas_tipo_trabajo")
@IdClass(mt_TipoTrabajo.Clave.class)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class mt_TipoTrabajo {

    public static final String GENERAL = "GENERAL";
    public static final String EVENTUAL = "EVENTUAL";

    @Id
    @Column(name = "categoria_id")
    private Long categoriaId;

    @Id
    @Column(name = "subcategoria_id")
    private Long subcategoriaId;

    @Column(nullable = false, length = 10)
    private String tipo;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class Clave implements Serializable {
        private Long categoriaId;
        private Long subcategoriaId;
    }
}
