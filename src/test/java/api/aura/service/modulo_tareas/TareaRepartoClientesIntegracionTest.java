package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.TareaDTO;
import api.aura.dto.modulo_tareas.TiempoDTO;
import api.aura.entity.Cliente;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_Categoria;
import api.aura.entity.modulo_tareas.mt_SubCategoria;
import api.aura.entity.modulo_tareas.mt_TipoTrabajo;
import api.aura.repository.ClienteRepository;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_CategoriaRepository;
import api.aura.repository.modulo_tareas.mt_SubCategoriaRepository;
import api.aura.repository.modulo_tareas.mt_TipoTrabajoRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** «Varios clientes»: el tiempo de una actividad en tanda se reparte entre los clientes marcados. */
@SpringBootTest(properties = {"workmeter.activo=true", "workmeter.repetitivas.cada-ms=3600000"})
class TareaRepartoClientesIntegracionTest {

    @Autowired private TareaRepartoClientesService reparto;
    @Autowired private TareaActividadService actividades;
    @Autowired private TareaService tareas;
    @Autowired private TareaTiempoService tiempo;
    @Autowired private TiposSubcategoria tipos;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private ClienteRepository clientes;
    @Autowired private mt_CategoriaRepository categorias;
    @Autowired private mt_SubCategoriaRepository subcategorias;
    @Autowired private mt_TipoTrabajoRepository tiposRepo;
    @Autowired private JdbcTemplate jdbc;

    private Usuario usuario;
    private mt_Categoria energetica;
    private mt_SubCategoria alarmas;
    private Cliente uno;
    private Cliente dos;

    @BeforeEach
    void preparar() {
        usuario = usuarios.save(Usuario.builder().nombre("Persona del reparto").nivelAcceso(3).build());
        // Revisión de alarmas de Gestión Energética (categoría por nombre o código) es de las actividades en tanda
        alarmas = subcategorias.save(mt_SubCategoria.builder().nombre("REP Alarmas").codigo("REV_ALM").activo(true).build());
        energetica = categorias.save(mt_Categoria.builder().nombre("GE").codigo("REPGE").activo(true)
                .subcategorias(new ArrayList<>(List.of(alarmas))).build());
        tiposRepo.save(mt_TipoTrabajo.builder().categoriaId(energetica.getId()).subcategoriaId(alarmas.getId()).tipo(mt_TipoTrabajo.GENERAL).build());
        tipos.olvidar();
        uno = clientes.save(Cliente.builder().nombre("REP Uno").cif("REPCIF001").build());
        dos = clientes.save(Cliente.builder().nombre("REP Dos").cif("REPCIF002").build());
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM modulotareas_tramos_tiempo WHERE usuario_id = ?", usuario.getId());
        String creadas = "SELECT id FROM modulotareas_tareas WHERE categoria_id = " + energetica.getId();
        for (String tabla : new String[]{"modulotareas_comentarios", "modulotareas_notificaciones", "modulotareas_tarea_historial"}) {
            jdbc.update("DELETE FROM " + tabla + " WHERE tarea_id IN (" + creadas + ")");
        }
        jdbc.update("DELETE FROM modulotareas_notificaciones WHERE usuario_id = ?", usuario.getId());
        jdbc.update("DELETE FROM modulotareas_tareas WHERE categoria_id = ?", energetica.getId());
        jdbc.update("DELETE FROM modulotareas_categorias_subcategorias WHERE categoria_id = ?", energetica.getId());
        jdbc.update("DELETE FROM modulotareas_tipo_trabajo WHERE categoria_id = ?", energetica.getId());
        jdbc.update("DELETE FROM modulotareas_subcategorias WHERE id = ?", alarmas.getId());
        jdbc.update("DELETE FROM modulotareas_categorias WHERE id = ?", energetica.getId());
        clientes.delete(uno);
        clientes.delete(dos);
        jdbc.update("DELETE FROM Usuarios WHERE id = ?", usuario.getId());
        tipos.olvidar();
    }

    @Test
    void lo_repartido_desde_una_categoria_interna_es_tiempo_del_cliente() {
        // La categoría pasa a ser Generales: sin cliente es trabajo interno
        jdbc.update("UPDATE modulotareas_categorias SET codigo = 'GEN', nombre = 'REP Generales' WHERE id = ?", energetica.getId());
        jdbc.update("UPDATE modulotareas_subcategorias SET codigo = 'FAC_CLI' WHERE id = ?", alarmas.getId());
        tipos.olvidar();
        TareaDTO interna = actividades.obtener(usuario.getId(), energetica.getId(), alarmas.getId(), null);
        assertThat(interna.getActividadInterna()).isTrue();
        assertThat(interna.getVariosClientes()).isTrue();
        LocalDateTime hoy = LocalDate.now().atStartOfDay();
        jdbc.update("INSERT INTO modulotareas_tramos_tiempo (tarea_id, usuario_id, inicio, fin) VALUES (?, ?, ?, ?)", interna.getId(),
                usuario.getId(), Timestamp.valueOf(hoy), Timestamp.valueOf(hoy.plusMinutes(6)));

        reparto.repartir(usuario.getId(), interna.getId(), List.of(new TiempoDTO.ParteCliente(uno.getId(), 6)));

        Long destino = jdbc.queryForObject("SELECT tarea_id FROM modulotareas_tramos_tiempo WHERE usuario_id = ?", Long.class, usuario.getId());
        TareaDTO delCliente = tareas.obtenerPorId(destino);
        assertThat(delCliente.getClienteRelacionadoId()).isEqualTo(uno.getId());
        assertThat(delCliente.getUsuarioAsignadoId()).isNull();
        assertThat(delCliente.getActividadInterna()).isNull();
        assertThat(delCliente.getVariosClientes()).isNull();
    }

    @Test
    void se_reparte_en_orden_de_reloj_sin_perder_ni_un_segundo() {
        TareaDTO varios = actividades.obtener(usuario.getId(), energetica.getId(), alarmas.getId(), null);
        assertThat(varios.getVariosClientes()).isTrue();
        // Dos ratos de hoy: 10 y 20 minutos
        LocalDateTime hoy = LocalDate.now().atStartOfDay();
        for (int[] rato : new int[][]{{0, 10}, {30, 50}}) {
            jdbc.update("INSERT INTO modulotareas_tramos_tiempo (tarea_id, usuario_id, inicio, fin) VALUES (?, ?, ?, ?)", varios.getId(),
                    usuario.getId(), Timestamp.valueOf(hoy.plusMinutes(rato[0])), Timestamp.valueOf(hoy.plusMinutes(rato[1])));
        }
        assertThat(reparto.pendiente(usuario.getId(), varios.getId())).isEqualTo(1800);
        // Mientras no se reparte sale en el mes como general: sin cliente y sin persona
        assertThat(tiempo.clientesPorMes(java.time.YearMonth.now(), 1).stream().filter(f -> "REP Alarmas".equals(f.getTipo())))
                .singleElement().satisfies(f -> {
                    assertThat(f.getCliente()).isNull();
                    assertThat(f.getUsuarioId()).isNull();
                    assertThat(f.getSegundos()).isEqualTo(1800);
                });

        reparto.repartir(usuario.getId(), varios.getId(),
                List.of(new TiempoDTO.ParteCliente(uno.getId(), 15), new TiempoDTO.ParteCliente(dos.getId(), 15)));

        List<String> tramos = jdbc.query("SELECT t.titulo, tr.inicio, tr.fin FROM modulotareas_tramos_tiempo tr "
                + "JOIN modulotareas_tareas t ON t.id = tr.tarea_id WHERE tr.usuario_id = ? ORDER BY tr.inicio", (fila, n) -> fila.getString(1)
                + " " + Duration.between(fila.getTimestamp(2).toInstant(), fila.getTimestamp(3).toInstant()).toMinutes(), usuario.getId());
        assertThat(tramos).containsExactly("REP Alarmas · REP Uno 10", "REP Alarmas · REP Uno 5", "REP Alarmas · REP Dos 15");
        assertThat(reparto.pendiente(usuario.getId(), varios.getId())).isZero();
        assertThatThrownBy(() -> reparto.repartir(usuario.getId(), varios.getId(), List.of(new TiempoDTO.ParteCliente(uno.getId(), 5))))
                .isInstanceOf(IllegalStateException.class);
    }
}
