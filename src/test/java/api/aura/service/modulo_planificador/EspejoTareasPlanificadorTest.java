package api.aura.service.modulo_planificador;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Cada cosa que cambia las tareas de un proyecto pide, una vez confirmada, que se pongan al día sus copias en la gestión de tareas; y un fallo
 * al copiar no impide crear ni cambiar el proyecto.
 */
@SpringBootTest(classes = planificador.pruebas.PlanificadorPruebasApp.class)
@org.springframework.test.context.ActiveProfiles("planificador")
@Import(EspejoTareasPlanificadorTest.Config.class)
class EspejoTareasPlanificadorTest {

    /** La gestión de tareas de mentira: anota lo que se le pide y puede fallar. */
    public static class EspejoDePrueba implements TareasEspejoPort {
        final List<String> pedidos = new ArrayList<>();
        boolean falla;

        @Override
        public void sincronizar(String proyectoId) {
            pedidos.add(proyectoId);
            if (falla) {
                throw new IllegalStateException("la gestión de tareas no responde");
            }
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        EspejoDePrueba espejoDePrueba() {
            return new EspejoDePrueba();
        }
    }

    @Autowired
    private ProyectoService proyectos;
    @Autowired
    private TareaProyectoService tareas;
    @Autowired
    private EspejoDePrueba espejo;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void limpiar() {
        for (String t : new String[]{"pl_actividad", "pl_devoluciones_material", "pl_tareas_proyecto", "pl_borradores", "pl_proyectos"}) {
            jdbc.execute("DELETE FROM " + t);
        }
        espejo.pedidos.clear();
        espejo.falla = false;
    }

    private String crearConPlantilla() {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("name", "Nave");
        cuerpo.put("start_date", "2030-01-01");
        cuerpo.put("template_id", "fotovoltaica");
        cuerpo.put("exclude_steps", List.of());
        return String.valueOf(proyectos.crear(cuerpo).get("id"));
    }

    private String primeraTarea(String proyectoId) {
        return String.valueOf(tareas.listar(proyectoId).get(0).get("id"));
    }

    @Test
    void crear_un_proyecto_con_plantilla_pide_sus_copias_una_vez() {
        String id = crearConPlantilla();

        assertEquals(List.of(id), espejo.pedidos);
    }

    @Test
    void crear_un_proyecto_sin_plantilla_tambien_lo_pide() {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("name", "Vacío");
        String id = String.valueOf(proyectos.crear(cuerpo).get("id"));

        assertEquals(List.of(id), espejo.pedidos);
    }

    @Test
    void un_fallo_al_copiar_no_impide_crear_el_proyecto() {
        espejo.falla = true;

        String id = crearConPlantilla();

        assertEquals(List.of(id), espejo.pedidos);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM pl_proyectos WHERE id = ?", Integer.class, id));
        assertTrue(jdbc.queryForObject("SELECT COUNT(*) FROM pl_tareas_proyecto WHERE proyecto_id = ?", Integer.class, id) > 20);
    }

    @Test
    void cambiar_una_tarea_la_crea_o_la_borra_lo_pide() {
        String id = crearConPlantilla();
        String tarea = primeraTarea(id);
        espejo.pedidos.clear();

        tareas.actualizar(tarea, new LinkedHashMap<>(Map.of("status", "doing")));
        assertEquals(List.of(id), espejo.pedidos);

        espejo.pedidos.clear();
        Map<String, Object> nueva = new LinkedHashMap<>();
        nueva.put("name", "Revisar el visado");
        nueva.put("start", "2030-02-01");
        nueva.put("end", "2030-02-03");
        tareas.crear(id, nueva);
        assertEquals(List.of(id), espejo.pedidos);

        espejo.pedidos.clear();
        tareas.eliminar(tarea);
        assertEquals(List.of(id), espejo.pedidos);
    }

    @Test
    void aportar_algo_a_una_tarea_pendiente_la_pone_en_curso_y_lo_pide() {
        String id = crearConPlantilla();
        String tarea = primeraTarea(id);
        espejo.pedidos.clear();

        Map<String, Object> nota = new LinkedHashMap<>();
        nota.put("kind", "note");
        nota.put("text", "Hecho");
        tareas.aportar(tarea, nota);

        assertEquals(List.of(id), espejo.pedidos);
    }

    @Test
    void cambiar_el_proyecto_lo_pide_porque_su_nombre_va_en_el_titulo_de_las_tareas() {
        String id = crearConPlantilla();
        espejo.pedidos.clear();

        proyectos.actualizar(id, new LinkedHashMap<>(Map.of("name", "Nave grande")));

        assertEquals(List.of(id), espejo.pedidos);
    }

    @Test
    void eliminar_el_proyecto_lo_pide_para_retirar_sus_copias() {
        String id = crearConPlantilla();
        espejo.pedidos.clear();

        proyectos.eliminar(id, "Nave");

        assertEquals(List.of(id), espejo.pedidos);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM pl_proyectos WHERE id = ?", Integer.class, id));
    }

    @Test
    void aplicar_la_plantilla_a_un_proyecto_vacio_lo_pide() {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("name", "Vacío");
        String id = String.valueOf(proyectos.crear(cuerpo).get("id"));
        espejo.pedidos.clear();

        Map<String, Object> plantilla = new LinkedHashMap<>();
        plantilla.put("template_id", "fotovoltaica");
        plantilla.put("start_date", LocalDate.of(2030, 1, 1).toString());
        proyectos.aplicarPlantilla(id, plantilla);

        assertEquals(List.of(id), espejo.pedidos);
    }

    @Test
    void al_mirar_un_proyecto_con_tareas_vencidas_las_prorroga_y_lo_pide() {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("name", "Antiguo");
        cuerpo.put("start_date", "2020-01-01");
        cuerpo.put("template_id", "fotovoltaica");
        cuerpo.put("exclude_steps", List.of());
        String id = String.valueOf(proyectos.crear(cuerpo).get("id"));
        espejo.pedidos.clear();

        tareas.listar(id);

        assertEquals(List.of(id), espejo.pedidos);
        espejo.pedidos.clear();
        tareas.listar(id);
        assertTrue(espejo.pedidos.isEmpty(), "ya prorrogadas, no hay nada que copiar");
    }
}
