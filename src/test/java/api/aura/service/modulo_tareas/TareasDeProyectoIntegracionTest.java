package api.aura.service.modulo_tareas;

import api.aura.config.UsuarioPlanificadorHolder;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_Categoria;
import api.aura.entity.modulo_tareas.mt_SubCategoria;
import api.aura.entity.modulo_tareas.mt_TareaEstado;
import api.aura.entity.modulo_tareas.mt_TareaTramo;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_planificador.pl_MetaRepository;
import api.aura.repository.modulo_planificador.pl_ProyectoRepository;
import api.aura.repository.modulo_planificador.pl_TareaProyectoRepository;
import api.aura.repository.modulo_tareas.mt_CategoriaRepository;
import api.aura.repository.modulo_tareas.mt_SubCategoriaRepository;
import api.aura.repository.modulo_tareas.mt_TareaEstadoRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import api.aura.service.modulo_planificador.EspejoTareasRelleno;
import api.aura.service.modulo_planificador.ProyectoService;
import api.aura.service.modulo_planificador.TareaProyectoService;
import api.aura.service.modulo_planificador.TareasEspejoPort;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * De punta a punta, con la base de datos de pruebas: al crear un proyecto sus tareas salen en la gestión de tareas, enlazadas al proyecto,
 * y siguen al Planificador cuando cambia, sin duplicarse.
 */
@SpringBootTest
class TareasDeProyectoIntegracionTest {

    @Autowired private ProyectoService proyectos;
    @Autowired private TareaProyectoService tareasProyecto;
    @Autowired private TareaService tareaService;
    @Autowired private TareasEspejoPort puerto;
    @Autowired private pl_ProyectoRepository proyectosRepo;
    @Autowired private pl_TareaProyectoRepository tareasProyectoRepo;
    @Autowired private pl_MetaRepository meta;
    @Autowired private mt_TareaEstadoRepository estados;
    @Autowired private mt_CategoriaRepository categorias;
    @Autowired private mt_SubCategoriaRepository subcategorias;
    @Autowired private mt_TareaTramoRepository tramos;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private JdbcTemplate jdbc;

    private Usuario creador;
    private Usuario ingeniero;
    private final List<Usuario> creados = new ArrayList<>();

    @BeforeEach
    void preparar() {
        limpiar();
        for (String grupo : new String[]{"ingenieria", "administracion", "coordinacion"}) {
            jdbc.update("DELETE FROM Usuarios WHERE grupo = ?", grupo);
        }
        creador = usuario("Ana Planificadora", null);
        ingeniero = usuario("Ingeniero Único", "ingenieria");
        usuario("Admin Uno", "administracion");
        usuario("Admin Dos", "administracion");
        UsuarioPlanificadorHolder.set(new UsuarioPlanificadorHolder.Usuario(creador.getNombre(), creador.getId(), 3));

        // Otras pruebas dejan estados en la base de datos compartida: los de esta van los primeros por orden y así son los que se eligen
        if (estados.findAllByOrderByOrdenAsc().stream().noneMatch(e -> "Pendiente".equals(e.getNombre()))) {
            estados.save(estado("Pendiente", -4, false, false, false));
            estados.save(estado("En Progreso", -3, true, false, false));
            estados.save(estado("Bloqueada", -2, false, true, false));
            estados.save(estado("Completada", -1, false, false, true));
        }
        if (categorias.findByCodigoAndActivoTrue("FV").isEmpty()) {
            List<mt_SubCategoria> subs = new ArrayList<>();
            for (String codigo : new String[]{"EST_ENC", "PRES_CTO", "COT_PROV", "PEDIDO", "DIR_OBRA", "PROY", "LEGAL", "LIC", "FIN_OCA", "FACT"}) {
                subs.add(subcategorias.findByCodigoAndActivoTrue(codigo).orElseGet(() -> subcategorias.save(
                        mt_SubCategoria.builder().nombre("Sub " + codigo).codigo(codigo).activo(true).build())));
            }
            categorias.save(mt_Categoria.builder().nombre("Fotovoltaicas").codigo("FV").descripcion("FV").activo(true).subcategorias(subs).build());
        }
    }

    @AfterEach
    void despues() {
        limpiar();
        UsuarioPlanificadorHolder.clear();
        meta.deleteById(EspejoTareasRelleno.CLAVE);
        for (Usuario u : creados) {
            jdbc.update("DELETE FROM Usuarios WHERE id = ?", u.getId());
        }
        creados.clear();
    }

    private void limpiar() {
        String delProyecto = "SELECT id FROM modulotareas_tareas WHERE proyecto_id IS NOT NULL";
        for (String tabla : new String[]{"modulotareas_tramos_tiempo", "modulotareas_comentarios", "modulotareas_notificaciones", "modulotareas_tarea_historial"}) {
            jdbc.execute("DELETE FROM " + tabla + " WHERE tarea_id IN (" + delProyecto + ")");
        }
        jdbc.execute("DELETE FROM modulotareas_tareas WHERE proyecto_id IS NOT NULL");
        // Los avisos que el Planificador manda a los grupos al terminar una tarea
        jdbc.execute("DELETE FROM modulotareas_notificaciones WHERE usuario_id IN (SELECT id FROM Usuarios WHERE grupo IN ('ingenieria', 'administracion', 'coordinacion') "
                + "OR nombre IN ('Ana Planificadora'))");
        for (String t : new String[]{"pl_actividad", "pl_devoluciones_material", "pl_tareas_proyecto", "pl_borradores", "pl_proyectos"}) {
            jdbc.execute("DELETE FROM " + t);
        }
    }

    private Usuario usuario(String nombre, String grupo) {
        Usuario u = usuarios.save(Usuario.builder().nombre(nombre).grupo(grupo).nivelAcceso(3).build());
        creados.add(u);
        return u;
    }

    private static mt_TareaEstado estado(String nombre, int orden, boolean cuentaTiempo, boolean bloqueo, boolean fin) {
        return mt_TareaEstado.builder().nombre(nombre).orden(orden).cuentaTiempo(cuentaTiempo).esBloqueo(bloqueo).estadoFinal(fin).build();
    }

    private String crearProyecto(String nombre) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("name", nombre);
        cuerpo.put("start_date", LocalDate.now().plusYears(1).toString());
        cuerpo.put("template_id", "fotovoltaica");
        cuerpo.put("exclude_steps", List.of());
        return String.valueOf(proyectos.crear(cuerpo).get("id"));
    }

    /** Las copias del proyecto, con lo que se ve de cada una. */
    private List<Map<String, Object>> copias(String proyectoId) {
        return jdbc.queryForList("""
                SELECT t.id, t.titulo, t.descripcion, t.fecha_inicio, t.fecha_vencimiento, t.fecha_finalizacion, t.proyecto_id, t.proyecto_nombre,
                       t.tarea_proyecto_id, t.usuario_asignado_id, t.usuario_creador_id, t.notificar, t.enviar_correo,
                       e.nombre AS estado, c.codigo AS categoria, s.codigo AS subcategoria
                FROM modulotareas_tareas t
                LEFT JOIN modulotareas_estados e ON e.id = t.estado_id
                LEFT JOIN modulotareas_categorias c ON c.id = t.categoria_id
                LEFT JOIN modulotareas_subcategorias s ON s.id = t.subcategoria_id
                WHERE t.proyecto_id = ? ORDER BY t.id""", proyectoId);
    }

    private Map<String, Object> copiaDe(String proyectoId, String tareaProyectoId) {
        return copias(proyectoId).stream().filter(c -> tareaProyectoId.equals(c.get("TAREA_PROYECTO_ID"))).findFirst().orElse(null);
    }

    private Set<String> idsDeTareasDelProyecto(String proyectoId) {
        Set<String> ids = new HashSet<>();
        tareasProyectoRepo.findByProyectoId(proyectoId).forEach(t -> ids.add(t.getId()));
        return ids;
    }

    private String tareaPorNombre(String proyectoId, String parteDelNombre) {
        return tareasProyectoRepo.findByProyectoId(proyectoId).stream().filter(t -> t.getNombre().contains(parteDelNombre))
                .map(t -> t.getId()).findFirst().orElseThrow();
    }

    // ------------------------------------------------------------------ crear

    @Test
    void al_crear_un_proyecto_sus_tareas_salen_en_la_gestion_de_tareas_enlazadas_al_proyecto() {
        String id = crearProyecto("Nave Lorca");

        Set<String> delPlanificador = idsDeTareasDelProyecto(id);
        List<Map<String, Object>> copias = copias(id);
        assertThat(delPlanificador).hasSizeGreaterThan(25);
        assertThat(copias).hasSameSizeAs(delPlanificador);
        Set<String> enlazadas = new HashSet<>();
        for (Map<String, Object> c : copias) {
            enlazadas.add((String) c.get("TAREA_PROYECTO_ID"));
            assertThat((String) c.get("TITULO")).startsWith("Nave Lorca: ");
            assertThat(c.get("PROYECTO_NOMBRE")).isEqualTo("Nave Lorca");
            assertThat(c.get("CATEGORIA")).isEqualTo("FV");
            assertThat(c.get("ESTADO")).isEqualTo("Pendiente");
            assertThat(c.get("USUARIO_CREADOR_ID")).isEqualTo(creador.getId());
            assertThat((Boolean) c.get("NOTIFICAR")).isFalse();
            assertThat((Boolean) c.get("ENVIAR_CORREO")).isFalse();
        }
        assertThat(enlazadas).isEqualTo(delPlanificador);
    }

    @Test
    void las_fechas_y_la_descripcion_son_las_de_la_tarea_del_planificador() {
        String id = crearProyecto("Nave Lorca");
        var tarea = tareasProyectoRepo.findById(tareaPorNombre(id, "Redactar proyecto técnico")).orElseThrow();

        Map<String, Object> copia = copiaDe(id, tarea.getId());

        assertThat(((java.sql.Timestamp) copia.get("FECHA_INICIO")).toLocalDateTime()).isEqualTo(tarea.getInicio().atStartOfDay());
        assertThat(((java.sql.Timestamp) copia.get("FECHA_VENCIMIENTO")).toLocalDateTime()).isEqualTo(tarea.getFin().atTime(23, 59));
        assertThat((String) copia.get("DESCRIPCION")).startsWith("FASE 3").contains(tarea.getDescripcion().substring(0, 20));
        assertThat(copia.get("SUBCATEGORIA")).isEqualTo("PROY");
    }

    @Test
    void la_subcategoria_la_fija_la_plantilla_en_los_pasos_que_lo_piden_y_facturar_es_facturacion() {
        String id = crearProyecto("Nave Lorca");

        assertThat(copiaDe(id, tareaPorNombre(id, "licencia de obras")).get("SUBCATEGORIA")).isEqualTo("LIC");
        assertThat(copiaDe(id, tareaPorNombre(id, "realizar pedidos")).get("SUBCATEGORIA")).isEqualTo("PEDIDO");
        assertThat(copiaDe(id, tareaPorNombre(id, "Final de obra")).get("SUBCATEGORIA")).isEqualTo("FIN_OCA");
        assertThat(copiaDe(id, tareaPorNombre(id, "Emitir factura anticipo")).get("SUBCATEGORIA")).isEqualTo("FACT");
        assertThat(copiaDe(id, tareaPorNombre(id, "Verificación final")).get("SUBCATEGORIA")).isNull();
    }

    @Test
    void quien_la_hace_sale_del_departamento_si_solo_hay_una_persona_en_su_grupo() {
        String id = crearProyecto("Nave Lorca");

        // Ingeniería tiene una sola persona; administración, dos; coordinación, ninguna
        assertThat(copiaDe(id, tareaPorNombre(id, "Redactar proyecto técnico")).get("USUARIO_ASIGNADO_ID")).isEqualTo(ingeniero.getId());
        assertThat(copiaDe(id, tareaPorNombre(id, "Redactar contrato")).get("USUARIO_ASIGNADO_ID")).isNull();
        assertThat(copiaDe(id, tareaPorNombre(id, "Revisión de material")).get("USUARIO_ASIGNADO_ID")).isNull();
    }

    // ------------------------------------------------------------------ sin duplicados

    @Test
    void sincronizar_otra_vez_no_duplica_nada() {
        String id = crearProyecto("Nave Lorca");
        List<Object> antes = copias(id).stream().map(c -> c.get("ID")).toList();

        puerto.sincronizar(id);
        puerto.sincronizar(id);

        assertThat(copias(id).stream().map(c -> c.get("ID")).toList()).isEqualTo(antes);
    }

    @Test
    void la_base_de_datos_no_deja_dos_copias_de_la_misma_tarea() {
        String id = crearProyecto("Nave Lorca");
        String tarea = (String) copias(id).get(0).get("TAREA_PROYECTO_ID");

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO modulotareas_tareas (titulo, prioridad, notificar, enviar_correo, fecha_creacion, proyecto_id, tarea_proyecto_id, "
                        + "duracion_activa_segundos, tiempo_bloqueado_segundos, total_bloqueos, fijada, notificado_proximo_vencimiento) "
                        + "VALUES ('Otra', 2, 0, 0, ?, ?, ?, 0, 0, 0, 0, 0)", LocalDateTime.now(), id, tarea))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void dos_proyectos_con_el_mismo_nombre_tienen_cada_uno_sus_copias() {
        String uno = crearProyecto("Nave");
        String otro = crearProyecto("Nave");

        assertThat(copias(uno)).hasSameSizeAs(idsDeTareasDelProyecto(uno));
        assertThat(copias(otro)).hasSameSizeAs(idsDeTareasDelProyecto(otro));
        assertThat(copias(uno).stream().map(c -> c.get("TAREA_PROYECTO_ID"))).doesNotContainAnyElementsOf(
                copias(otro).stream().map(c -> c.get("TAREA_PROYECTO_ID")).toList());
    }

    // ------------------------------------------------------------------ seguir al Planificador

    @Test
    void el_estado_de_la_tarea_del_planificador_pasa_a_su_copia_con_historial() {
        String id = crearProyecto("Nave Lorca");
        String tarea = tareaPorNombre(id, "Redactar proyecto técnico");

        tareasProyecto.actualizar(tarea, new LinkedHashMap<>(Map.of("status", "doing")));
        assertThat(copiaDe(id, tarea).get("ESTADO")).isEqualTo("En Progreso");

        Map<String, Object> bloqueo = new LinkedHashMap<>();
        bloqueo.put("status", "blocked");
        bloqueo.put("status_reason", "Falta el visado");
        tareasProyecto.actualizar(tarea, bloqueo);
        assertThat(copiaDe(id, tarea).get("ESTADO")).isEqualTo("Bloqueada");
        Number copiaId = (Number) copiaDe(id, tarea).get("ID");
        assertThat(jdbc.queryForObject("SELECT motivo_bloqueo FROM modulotareas_tareas WHERE id = ?", String.class, copiaId)).isEqualTo("Falta el visado");

        tareasProyecto.actualizar(tarea, new LinkedHashMap<>(Map.of("status", "doing")));
        assertThat(copiaDe(id, tarea).get("ESTADO")).isEqualTo("En Progreso");
        // Creación + En Progreso + Bloqueada + En Progreso
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM modulotareas_tarea_historial WHERE tarea_id = ?", Integer.class, copiaId)).isEqualTo(4);
    }

    @Test
    void una_tarea_hecha_en_el_planificador_queda_completada() {
        String id = crearProyecto("Nave Lorca");
        // Una sin documentos obligatorios que aportar: se puede dar por hecha directamente
        String tarea = tareasProyectoRepo.findByProyectoId(id).stream().filter(t -> t.getEntregables().isEmpty()).map(t -> t.getId()).findFirst().orElseThrow();
        tareasProyecto.actualizar(tarea, new LinkedHashMap<>(Map.of("status", "doing")));

        tareasProyecto.actualizar(tarea, new LinkedHashMap<>(Map.of("status", "done")));

        Map<String, Object> copia = copiaDe(id, tarea);
        assertThat(copia.get("ESTADO")).isEqualTo("Completada");
        assertThat(copia.get("FECHA_FINALIZACION")).isNotNull();
    }

    @Test
    void renombrar_el_proyecto_y_mover_fechas_se_ve_en_las_copias() {
        String id = crearProyecto("Nave Lorca");
        String tarea = tareaPorNombre(id, "Redactar proyecto técnico");

        proyectos.actualizar(id, new LinkedHashMap<>(Map.of("name", "Nave Grande")));
        Map<String, Object> copia = copiaDe(id, tarea);
        assertThat((String) copia.get("TITULO")).startsWith("Nave Grande: ");
        assertThat(copia.get("PROYECTO_NOMBRE")).isEqualTo("Nave Grande");

        Map<String, Object> fechas = new LinkedHashMap<>();
        fechas.put("start", LocalDate.now().plusYears(1).plusDays(50).toString());
        fechas.put("end", LocalDate.now().plusYears(1).plusDays(60).toString());
        tareasProyecto.actualizar(tarea, fechas);
        var delPlanificador = tareasProyectoRepo.findById(tarea).orElseThrow();
        assertThat(delPlanificador.getFin()).isEqualTo(LocalDate.now().plusYears(1).plusDays(60));
        Map<String, Object> movida = copiaDe(id, tarea);
        assertThat(((java.sql.Timestamp) movida.get("FECHA_INICIO")).toLocalDateTime()).isEqualTo(delPlanificador.getInicio().atStartOfDay());
        assertThat(((java.sql.Timestamp) movida.get("FECHA_VENCIMIENTO")).toLocalDateTime()).isEqualTo(delPlanificador.getFin().atTime(23, 59));
    }

    @Test
    void una_tarea_nueva_en_el_proyecto_tiene_su_copia_y_al_borrarla_desaparece() {
        String id = crearProyecto("Nave Lorca");
        int antes = copias(id).size();

        Map<String, Object> nueva = new LinkedHashMap<>();
        nueva.put("name", "Revisar el visado");
        nueva.put("start", LocalDate.now().plusYears(1).plusDays(40).toString());
        nueva.put("end", LocalDate.now().plusYears(1).plusDays(42).toString());
        String tarea = String.valueOf(tareasProyecto.crear(id, nueva).get("id"));
        assertThat(copias(id)).hasSize(antes + 1);
        assertThat(copiaDe(id, tarea).get("TITULO")).isEqualTo("Nave Lorca: Revisar el visado");

        tareasProyecto.eliminar(tarea);
        assertThat(copias(id)).hasSize(antes);
        assertThat(copiaDe(id, tarea)).isNull();
    }

    // ------------------------------------------------------------------ retirar

    @Test
    void borrar_la_tarea_conserva_la_copia_que_tiene_tiempo_cronometrado() {
        String id = crearProyecto("Nave Lorca");
        String tarea = tareaPorNombre(id, "Redactar proyecto técnico");
        Number copiaId = (Number) copiaDe(id, tarea).get("ID");
        tramos.save(mt_TareaTramo.builder().tarea(tareaRef(copiaId.longValue())).usuario(ingeniero)
                .inicio(LocalDateTime.now().minusHours(2)).fin(LocalDateTime.now().minusHours(1)).cierre(mt_TareaTramo.CIERRE_MANUAL).build());

        tareasProyecto.eliminar(tarea);

        Map<String, Object> conservada = jdbc.queryForMap("SELECT proyecto_id, tarea_proyecto_id, proyecto_nombre FROM modulotareas_tareas WHERE id = ?", copiaId);
        assertThat(conservada.get("PROYECTO_ID")).isEqualTo(id);
        assertThat(conservada.get("TAREA_PROYECTO_ID")).isNull();
        assertThat(conservada.get("PROYECTO_NOMBRE")).isEqualTo("Nave Lorca");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM modulotareas_tramos_tiempo WHERE tarea_id = ?", Integer.class, copiaId)).isEqualTo(1);
        // Ya es una tarea normal: se puede eliminar desde la gestión de tareas (en MariaDB su tiempo se va con ella por el ON DELETE CASCADE)
        jdbc.update("DELETE FROM modulotareas_tramos_tiempo WHERE tarea_id = ?", copiaId);
        tareaService.eliminar(copiaId.longValue());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM modulotareas_tareas WHERE id = ?", Integer.class, copiaId)).isZero();
    }

    @Test
    void eliminar_el_proyecto_retira_las_copias_y_conserva_las_que_tienen_tiempo() {
        String id = crearProyecto("Nave Lorca");
        String conTiempo = tareaPorNombre(id, "Redactar proyecto técnico");
        Number copiaId = (Number) copiaDe(id, conTiempo).get("ID");
        tramos.save(mt_TareaTramo.builder().tarea(tareaRef(copiaId.longValue())).usuario(ingeniero)
                .inicio(LocalDateTime.now().minusHours(2)).fin(LocalDateTime.now().minusHours(1)).cierre(mt_TareaTramo.CIERRE_MANUAL).build());

        proyectos.eliminar(id, "Nave Lorca");

        List<Map<String, Object>> quedan = copias(id);
        assertThat(quedan).hasSize(1);
        assertThat(quedan.get(0).get("ID")).isEqualTo(copiaId);
        assertThat(quedan.get(0).get("TAREA_PROYECTO_ID")).isNull();
    }

    // ------------------------------------------------------------------ desde la gestión de tareas

    @Test
    void la_copia_no_se_elimina_ni_cambia_de_estado_desde_la_gestion_de_tareas() {
        String id = crearProyecto("Nave Lorca");
        Number copiaId = (Number) copias(id).get(0).get("ID");

        assertThatThrownBy(() -> tareaService.eliminar(copiaId.longValue())).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Planificador");
        api.aura.dto.modulo_tareas.CambioEstadoRequest cambio = new api.aura.dto.modulo_tareas.CambioEstadoRequest();
        cambio.setEstadoId(estados.findAllByOrderByOrdenAsc().get(1).getId());
        assertThatThrownBy(() -> tareaService.cambiarEstado(copiaId.longValue(), cambio)).isInstanceOf(IllegalArgumentException.class);
        assertThat(copias(id)).isNotEmpty();
    }

    @Test
    void la_lista_de_tareas_dice_de_que_proyecto_es_cada_copia() {
        String id = crearProyecto("Nave Lorca");

        var delProyecto = tareaService.obtenerTodas().stream().filter(t -> id.equals(t.getProyectoId())).toList();

        assertThat(delProyecto).hasSameSizeAs(idsDeTareasDelProyecto(id));
        assertThat(delProyecto).allSatisfy(t -> {
            assertThat(t.getProyectoNombre()).isEqualTo("Nave Lorca");
            assertThat(t.getTareaProyectoId()).isNotBlank();
            assertThat(t.getCategoriaNombre()).isEqualTo("Fotovoltaicas");
        });
    }

    // ------------------------------------------------------------------ proyectos que ya había

    @Test
    void el_relleno_copia_los_proyectos_que_no_tenian_copias_y_solo_una_vez() {
        String id = crearProyecto("Nave Lorca");
        int tareas = copias(id).size();
        jdbc.update("DELETE FROM modulotareas_tarea_historial WHERE tarea_id IN (SELECT id FROM modulotareas_tareas WHERE proyecto_id = ?)", id);
        jdbc.update("DELETE FROM modulotareas_tareas WHERE proyecto_id = ?", id);
        assertThat(copias(id)).isEmpty();
        EspejoTareasRelleno relleno = new EspejoTareasRelleno(proyectosRepo, meta, puerto);

        assertThat(relleno.rellenar()).isEqualTo(1);
        assertThat(copias(id)).hasSize(tareas);

        jdbc.update("DELETE FROM modulotareas_tarea_historial WHERE tarea_id IN (SELECT id FROM modulotareas_tareas WHERE proyecto_id = ?)", id);
        jdbc.update("DELETE FROM modulotareas_tareas WHERE proyecto_id = ?", id);
        assertThat(relleno.rellenar()).isZero();
        assertThat(copias(id)).isEmpty();
    }

    private api.aura.entity.modulo_tareas.mt_Tarea tareaRef(long id) {
        return api.aura.entity.modulo_tareas.mt_Tarea.builder().id(id).build();
    }
}
