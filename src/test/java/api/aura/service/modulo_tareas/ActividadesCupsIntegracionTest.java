package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.TareaCupsDTO;
import api.aura.dto.modulo_tareas.TareaDTO;
import api.aura.dto.modulo_tareas.TiempoDTO;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_Categoria;
import api.aura.entity.modulo_tareas.mt_SubCategoria;
import api.aura.entity.modulo_tareas.mt_TipoTrabajo;
import api.aura.entity.modulo_tareas.mt_TareaEstado;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_CategoriaRepository;
import api.aura.repository.modulo_tareas.mt_SubCategoriaRepository;
import api.aura.repository.modulo_tareas.mt_TipoTrabajoRepository;
import api.aura.repository.modulo_tareas.mt_TareaEstadoRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Actividades (trabajo persistente), «volver a lo anterior» y CUPS trabajados, con la base de datos de pruebas. */
@SpringBootTest
class ActividadesCupsIntegracionTest {

    @Autowired private TareaActividadService actividades;
    @Autowired private TareaCupsService cups;
    @Autowired private TareaLlamadaService llamadaService;
    @Autowired private api.aura.repository.ClienteRepository clientes;
    @Autowired private TareaTiempoService tiempo;
    @Autowired private TareaService tareaService;
    @Autowired private TiposSubcategoria tipos;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private mt_CategoriaRepository categorias;
    @Autowired private mt_SubCategoriaRepository subcategorias;
    @Autowired private mt_TipoTrabajoRepository tiposRepo;
    @Autowired private mt_TareaEstadoRepository estados;
    @Autowired private JdbcTemplate jdbc;

    private Usuario usuario;
    private mt_Categoria categoria;
    private mt_SubCategoria llamadas;
    private mt_SubCategoria switching;
    private mt_TareaEstado pendiente;
    private mt_TareaEstado enCurso;
    private mt_TareaEstado fin;

    @BeforeEach
    void preparar() {
        usuario = usuarios.save(Usuario.builder().nombre("Persona de actividades").nivelAcceso(3).build());
        pendiente = estados.save(mt_TareaEstado.builder().nombre("ACT Pendiente").orden(-60).cuentaTiempo(false).esBloqueo(false).estadoFinal(false).build());
        enCurso = estados.save(mt_TareaEstado.builder().nombre("ACT En curso").orden(-59).cuentaTiempo(true).esBloqueo(false).estadoFinal(false).build());
        fin = estados.save(mt_TareaEstado.builder().nombre("ACT Final").orden(-58).cuentaTiempo(false).esBloqueo(false).estadoFinal(true).build());
        llamadas = subcategorias.save(mt_SubCategoria.builder().nombre("ACT Llamadas").codigo("LLAM").activo(true).build());
        switching = subcategorias.save(mt_SubCategoria.builder().nombre("ACT Switching").codigo("ACTSWI").activo(true).build());
        categoria = categorias.save(mt_Categoria.builder().nombre("ACT Categoría").codigo("ACTCAT").activo(true)
                .subcategorias(new ArrayList<>(List.of(llamadas, switching))).build());
        tiposRepo.save(mt_TipoTrabajo.builder().categoriaId(categoria.getId()).subcategoriaId(llamadas.getId()).tipo(mt_TipoTrabajo.GENERAL).build());
        tipos.olvidar();
    }

    @AfterEach
    void limpiar() {
        Integer u = usuario.getId();
        String suyas = "SELECT id FROM modulotareas_tareas WHERE usuario_asignado_id = " + u;
        jdbc.update("DELETE FROM modulotareas_tarea_cups WHERE usuario_id = ?", u);
        jdbc.update("DELETE FROM modulotareas_tramos_tiempo WHERE usuario_id = ?", u);
        for (String tabla : new String[]{"modulotareas_comentarios", "modulotareas_notificaciones", "modulotareas_tarea_historial"}) {
            jdbc.update("DELETE FROM " + tabla + " WHERE tarea_id IN (" + suyas + ")");
        }
        jdbc.update("DELETE FROM modulotareas_notificaciones WHERE usuario_id = ?", u);
        jdbc.update("DELETE FROM modulotareas_tareas WHERE usuario_asignado_id = ?", u);
        jdbc.update("DELETE FROM modulotareas_categorias_subcategorias WHERE categoria_id = ?", categoria.getId());
        jdbc.update("DELETE FROM modulotareas_tipo_trabajo WHERE categoria_id = ?", categoria.getId());
        jdbc.update("DELETE FROM modulotareas_subcategorias WHERE id IN (?, ?)", llamadas.getId(), switching.getId());
        jdbc.update("DELETE FROM modulotareas_categorias WHERE id = ?", categoria.getId());
        jdbc.update("DELETE FROM modulotareas_estados WHERE id IN (?, ?, ?)", pendiente.getId(), enCurso.getId(), fin.getId());
        jdbc.update("DELETE FROM Usuarios WHERE id = ?", usuario.getId());
        tipos.olvidar();
    }

    @Test
    void la_actividad_se_crea_una_vez_y_despues_se_reutiliza() {
        TareaDTO primera = actividades.obtener(usuario.getId(), categoria.getId(), llamadas.getId(), null);
        TareaDTO segunda = actividades.obtener(usuario.getId(), categoria.getId(), llamadas.getId(), null);

        assertThat(primera.getTitulo()).isEqualTo("ACT Llamadas · General");
        assertThat(segunda.getId()).isEqualTo(primera.getId());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM modulotareas_tareas WHERE usuario_asignado_id = ?", Integer.class, usuario.getId()))
                .isEqualTo(1);
    }

    @Test
    void una_actividad_completada_se_sustituye_por_una_nueva() {
        TareaDTO primera = actividades.obtener(usuario.getId(), categoria.getId(), llamadas.getId(), null);
        jdbc.update("UPDATE modulotareas_tareas SET estado_id = ? WHERE id = ?", fin.getId(), primera.getId());

        TareaDTO nueva = actividades.obtener(usuario.getId(), categoria.getId(), llamadas.getId(), null);

        assertThat(nueva.getId()).isNotEqualTo(primera.getId());
    }

    @Test
    void el_catalogo_trae_la_actividad_persistente_y_no_el_trabajo_puntual() {
        var catalogo = actividades.catalogo().stream().filter(c -> c.getCategoriaId().equals(categoria.getId())).findFirst().orElseThrow();

        assertThat(catalogo.getActividades()).extracting(a -> a.getNombre()).containsExactly("ACT Llamadas");
        assertThatThrownBy(() -> actividades.obtener(usuario.getId(), categoria.getId(), switching.getId(), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tras_la_llamada_se_vuelve_a_la_tarea_de_antes() {
        TareaDTO nueva = new TareaDTO();
        nueva.setTitulo("ACT Facturación del mes");
        nueva.setUsuarioAsignadoId(usuario.getId());
        nueva.setUsuarioCreadorId(usuario.getId());
        nueva.setEstadoId(pendiente.getId());
        TareaDTO normal = tareaService.crear(nueva);
        TareaDTO llamada = actividades.obtener(usuario.getId(), categoria.getId(), llamadas.getId(), null);

        tiempo.iniciar(normal.getId(), usuario.getId());
        TiempoDTO.Estado enLlamada = tiempo.iniciar(llamada.getId(), usuario.getId());
        assertThat(enLlamada.getTareaId()).isEqualTo(llamada.getId());

        TiempoDTO.Estado vuelta = tiempo.volver(usuario.getId());

        assertThat(vuelta.isActivo()).isTrue();
        assertThat(vuelta.getTareaId()).isEqualTo(normal.getId());
    }

    @Test
    void la_llamada_interrumpe_la_tarea_pasa_al_cliente_y_al_colgar_se_vuelve() {
        api.aura.entity.Cliente acme = clientes.save(api.aura.entity.Cliente.builder().nombre("ACT Acme").cif("ACTCIF001").build());
        try {
            TareaDTO nueva = new TareaDTO();
            nueva.setTitulo("ACT Revisión de facturas");
            nueva.setUsuarioAsignadoId(usuario.getId());
            nueva.setUsuarioCreadorId(usuario.getId());
            nueva.setCategoriaId(categoria.getId());
            nueva.setEstadoId(pendiente.getId());
            TareaDTO normal = tareaService.crear(nueva);
            tiempo.iniciar(normal.getId(), usuario.getId());

            TiempoDTO.Estado enLlamada = llamadaService.iniciar(usuario.getId());
            assertThat(enLlamada.isActivo()).isTrue();
            assertThat(enLlamada.getTareaTitulo()).isEqualTo("ACT Llamadas · General");
            // Pulsar otra vez no empieza otra llamada
            assertThat(llamadaService.iniciar(usuario.getId()).getTareaId()).isEqualTo(enLlamada.getTareaId());

            TiempoDTO.Estado colgada = llamadaService.colgar(usuario.getId());
            assertThat(colgada.getTareaId()).isEqualTo(normal.getId());

            // El cliente se indica al final: todo el tiempo de la llamada pasa a la actividad de ese cliente
            llamadaService.clienteDeLaUltima(usuario.getId(), acme.getId());
            List<String> titulos = jdbc.queryForList("SELECT t.titulo FROM modulotareas_tramos_tiempo tr JOIN modulotareas_tareas t ON t.id = tr.tarea_id "
                    + "WHERE tr.usuario_id = ? AND tr.fin IS NOT NULL AND t.titulo LIKE 'ACT Llamadas%'", String.class, usuario.getId());
            assertThat(titulos).containsExactly("ACT Llamadas · ACT Acme");
            assertThatThrownBy(() -> llamadaService.colgar(usuario.getId())).isInstanceOf(IllegalStateException.class);
        } finally {
            jdbc.update("DELETE FROM modulotareas_tramos_tiempo WHERE usuario_id = ?", usuario.getId());
            jdbc.update("DELETE FROM modulotareas_tarea_historial WHERE tarea_id IN (SELECT id FROM modulotareas_tareas WHERE cliente_id = ?)", acme.getId());
            jdbc.update("DELETE FROM modulotareas_notificaciones WHERE tarea_id IN (SELECT id FROM modulotareas_tareas WHERE cliente_id = ?)", acme.getId());
            jdbc.update("DELETE FROM modulotareas_tareas WHERE cliente_id = ?", acme.getId());
            clientes.delete(acme);
        }
    }

    @Test
    void una_llamada_registrada_a_posteriori_cede_sus_minutos_sin_duplicar_tiempo() {
        TareaDTO nueva = new TareaDTO();
        nueva.setTitulo("ACT Informe trimestral");
        nueva.setUsuarioAsignadoId(usuario.getId());
        nueva.setUsuarioCreadorId(usuario.getId());
        nueva.setCategoriaId(categoria.getId());
        nueva.setEstadoId(pendiente.getId());
        TareaDTO normal = tareaService.crear(nueva);
        tiempo.iniciar(normal.getId(), usuario.getId());
        // La tarea lleva 30 minutos corriendo
        jdbc.update("UPDATE modulotareas_tramos_tiempo SET inicio = ? WHERE usuario_id = ? AND fin IS NULL",
                java.sql.Timestamp.valueOf(java.time.LocalDateTime.now().minusMinutes(30)), usuario.getId());

        // Llamada de hace 10 minutos a hace 4: dura 6 y lo demás sigue siendo de la tarea
        java.time.Instant ahora = java.time.Instant.now();
        TiempoDTO.Estado estado = llamadaService.registrar(usuario.getId(), ahora.minusSeconds(600), ahora.minusSeconds(240), null);

        assertThat(estado.getTareaId()).isEqualTo(normal.getId());
        List<java.util.Map<String, Object>> tramos = jdbc.queryForList(
                "SELECT t.titulo, tr.inicio, tr.fin FROM modulotareas_tramos_tiempo tr JOIN modulotareas_tareas t ON t.id = tr.tarea_id "
                        + "WHERE tr.usuario_id = ? ORDER BY tr.inicio", usuario.getId());
        assertThat(tramos).hasSize(3);
        assertThat(tramos.get(0).get("titulo")).isEqualTo("ACT Informe trimestral");
        assertThat(segundos(tramos.get(0))).as("la tarea cede los minutos de la llamada").isBetween(19 * 60 + 55L, 20 * 60 + 5L);
        assertThat(tramos.get(1).get("titulo")).isEqualTo("ACT Llamadas · General");
        assertThat(segundos(tramos.get(1))).isBetween(5 * 60 + 55L, 6 * 60 + 5L);
        assertThat(tramos.get(2).get("titulo")).isEqualTo("ACT Informe trimestral");
        assertThat(tramos.get(2).get("fin")).as("la tarea sigue corriendo").isNull();
        assertThat(tramos.get(0).get("fin")).as("sin huecos ni solapes").isEqualTo(tramos.get(1).get("inicio"));
        assertThat(tramos.get(1).get("fin")).isEqualTo(tramos.get(2).get("inicio"));
    }

    @Test
    void las_horas_de_una_llamada_registrada_se_validan() {
        java.time.Instant ahora = java.time.Instant.now();
        assertThatThrownBy(() -> llamadaService.registrar(usuario.getId(), ahora.minusSeconds(60), ahora.minusSeconds(120), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> llamadaService.registrar(usuario.getId(), ahora.minusSeconds(60), ahora.plusSeconds(600), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> llamadaService.registrar(usuario.getId(), ahora.minusSeconds(5 * 3600), ahora, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> llamadaService.registrar(usuario.getId(), null, ahora, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static long segundos(java.util.Map<String, Object> tramo) {
        java.time.LocalDateTime fin = tramo.get("fin") == null ? java.time.LocalDateTime.now() : ((java.sql.Timestamp) tramo.get("fin")).toLocalDateTime();
        return java.time.Duration.between(((java.sql.Timestamp) tramo.get("inicio")).toLocalDateTime(), fin).getSeconds();
    }

    @Test
    void colgar_sin_llamada_avisa() {
        assertThatThrownBy(() -> llamadaService.colgar(usuario.getId())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void los_cups_se_anotan_una_vez_al_dia_y_se_consultan_por_cups() {
        TareaDTO llamada = actividades.obtener(usuario.getId(), categoria.getId(), llamadas.getId(), null);

        List<TareaCupsDTO.Marca> primera = cups.marcar(llamada.getId(), usuario.getId(), false, List.of("es0021 0000 0000 0001 aa", "ES0021000000000002BB"));
        List<TareaCupsDTO.Marca> repetida = cups.marcar(llamada.getId(), usuario.getId(), false, List.of("ES0021000000000001AA"));

        assertThat(primera).hasSize(2);
        assertThat(repetida).isEmpty();
        assertThat(cups.listar(llamada.getId())).extracting(TareaCupsDTO.Marca::cups)
                .containsExactlyInAnyOrder("ES0021000000000001AA", "ES0021000000000002BB");
        assertThat(cups.historial("es0021000000000001aa", usuario.getId(), false)).hasSize(1)
                .first().extracting(TareaCupsDTO.Historial::tareaId).isEqualTo(llamada.getId());
    }
}
