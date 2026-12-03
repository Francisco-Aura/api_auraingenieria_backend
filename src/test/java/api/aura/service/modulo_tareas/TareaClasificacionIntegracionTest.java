package api.aura.service.modulo_tareas;

import api.aura.entity.modulo_tareas.mt_Categoria;
import api.aura.entity.modulo_tareas.mt_ProductoCategoria;
import api.aura.entity.modulo_tareas.mt_SubCategoria;
import api.aura.entity.modulo_tareas.mt_TipoTrabajo;
import api.aura.entity.tablas_maestras.TBProductos;
import api.aura.repository.modulo_tareas.mt_CategoriaRepository;
import api.aura.repository.modulo_tareas.mt_ProductoCategoriaRepository;
import api.aura.repository.modulo_tareas.mt_SubCategoriaRepository;
import api.aura.repository.modulo_tareas.mt_TipoTrabajoRepository;
import api.aura.repository.tablas_maestras.TBProductosRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** El repaso de la clasificación y de los productos que se hace en cada arranque, con la base de datos de pruebas. */
@SpringBootTest(properties = {"workmeter.activo=true", "workmeter.repetitivas.cada-ms=3600000"})
class TareaClasificacionIntegracionTest {

    @Autowired private TareaClasificacionService clasificacion;
    @Autowired private mt_CategoriaRepository categorias;
    @Autowired private mt_SubCategoriaRepository subcategorias;
    @Autowired private mt_TipoTrabajoRepository tipos;
    @Autowired private mt_ProductoCategoriaRepository productoCategoria;
    @Autowired private TBProductosRepository productos;
    @Autowired private JdbcTemplate jdbc;

    private mt_Categoria categoria;
    private mt_SubCategoria llamadas;
    private TBProductos producto;

    @AfterEach
    void limpiar() {
        if (producto != null) {
            productoCategoria.deleteById(new mt_ProductoCategoria.Clave(producto.getId(), categoria.getId()));
            productos.delete(producto);
        }
        jdbc.update("DELETE FROM modulotareas_tipo_trabajo WHERE categoria_id = ?", categoria.getId());
        jdbc.update("DELETE FROM modulotareas_categorias_subcategorias WHERE categoria_id = ?", categoria.getId());
        categorias.deleteById(categoria.getId());
        subcategorias.delete(llamadas);
    }

    @Test
    void avisa_de_lo_que_falta_y_lo_anota_en_un_repaso_posterior_sin_duplicar() {
        llamadas = subcategorias.save(mt_SubCategoria.builder().nombre("Llamadas Telefónicas").codigo("LLAM").activo(true).build());
        categoria = categorias.save(mt_Categoria.builder().nombre("Telemedida").codigo("TM").activo(true)
                .subcategorias(new ArrayList<>(List.of(llamadas))).build());

        List<String> avisos = clasificacion.repasar();

        assertThat(tipos.existsById(new mt_TipoTrabajo.Clave(categoria.getId(), llamadas.getId()))).isTrue();
        assertThat(avisos).anySatisfy(a -> assertThat(a).contains("Telemedida").contains("INCID"))
                .anySatisfy(a -> assertThat(a).contains("producto «Telemedida»"));

        // El producto aparece después: el siguiente repaso lo recoge aunque difiera en mayúsculas o espacios
        producto = productos.save(TBProductos.builder().nombre(" TELEMEDIDA ").build());
        clasificacion.repasar();
        List<String> otraVez = clasificacion.repasar();

        assertThat(productoCategoria.existsById(new mt_ProductoCategoria.Clave(producto.getId(), categoria.getId()))).isTrue();
        assertThat(otraVez).noneSatisfy(a -> assertThat(a).contains("producto «Telemedida»"));
    }
}
