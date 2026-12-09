package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.TareaDTO;
import api.aura.dto.modulo_tareas.TiempoDTO;
import api.aura.entity.Cliente;
import api.aura.entity.Servicio;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_Categoria;
import api.aura.entity.modulo_tareas.mt_ProductoCategoria;
import api.aura.entity.modulo_tareas.mt_SubCategoria;
import api.aura.entity.modulo_tareas.mt_TareaEstado;
import api.aura.entity.modulo_tareas.mt_TareaTramo;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import api.aura.entity.modulo_tareas.mt_TipoTrabajo;
import api.aura.entity.tablas_maestras.TBProductos;
import api.aura.repository.ClienteRepository;
import api.aura.repository.ServicioRepository;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_CategoriaRepository;
import api.aura.repository.modulo_tareas.mt_ProductoCategoriaRepository;
import api.aura.repository.modulo_tareas.mt_SubCategoriaRepository;
import api.aura.repository.modulo_tareas.mt_TareaEstadoRepository;
import api.aura.repository.modulo_tareas.mt_TipoTrabajoRepository;
import api.aura.repository.tablas_maestras.TBProductosRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Tareas repetitivas compartidas que abren los servicios contratados de cada cliente, con la base de datos de pruebas. */
@SpringBootTest(properties = {"workmeter.activo=true", "workmeter.repetitivas.cada-ms=3600000"})
class TareasRepetitivasIntegracionTest {

    @Autowired private TareaRepetitivaService repetitivas;
    @Autowired private TareaActividadService actividades;
    @Autowired private TareaTiempoService tiempo;
    @Autowired private TareaService tareaService;
    @Autowired private TiposSubcategoria tipos;
    @Autowired private ClienteRepository clientes;
    @Autowired private ServicioRepository servicios;
    @Autowired private TBProductosRepository productos;
    @Autowired private mt_ProductoCategoriaRepository productoCategoria;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private mt_CategoriaRepository categorias;
    @Autowired private mt_SubCategoriaRepository subcategorias;
    @Autowired private mt_TipoTrabajoRepository tiposRepo;
    @Autowired private mt_TareaEstadoRepository estados;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private mt_TareaTramoRepository tramos;
    @Autowired private mt_TareaRepository tareasRepo;

    private Usuario ana;
    private Usuario luis;
    private Cliente cliente;
    private TBProductos producto;
    private mt_Categoria categoria;
    private mt_SubCategoria llamadas;
    private mt_SubCategoria revision;
    private mt_SubCategoria puntual;
    private final List<mt_TareaEstado> propios = new ArrayList<>();
    private final List<Servicio> contratados = new ArrayList<>();

    @BeforeEach
    void preparar() {
        ana = usuarios.save(Usuario.builder().nombre("REP Ana").nivelAcceso(3).build());
        luis = usuarios.save(Usuario.builder().nombre("REP Luis").nivelAcceso(3).build());
        propios.add(estados.save(mt_TareaEstado.builder().nombre("REP Pendiente").orden(-90).cuentaTiempo(false).esBloqueo(false).estadoFinal(false).build()));
        propios.add(estados.save(mt_TareaEstado.builder().nombre("REP En curso").orden(-89).cuentaTiempo(true).esBloqueo(false).estadoFinal(false).build()));
        llamadas = subcategorias.save(mt_SubCategoria.builder().nombre("REP Llamadas").codigo("REPLLAM").activo(true).build());
        revision = subcategorias.save(mt_SubCategoria.builder().nombre("REP Revisión").codigo("REPREV").activo(true).build());
        puntual = subcategorias.save(mt_SubCategoria.builder().nombre("REP Puntual").codigo("REPPUN").activo(true).build());
        categoria = categorias.save(mt_Categoria.builder().nombre("REP Categoría").codigo("REPCAT").activo(true)
                .subcategorias(new ArrayList<>(List.of(llamadas, revision, puntual))).build());
        for (mt_SubCategoria s : List.of(llamadas, revision)) {
            tiposRepo.save(mt_TipoTrabajo.builder().categoriaId(categoria.getId()).subcategoriaId(s.getId()).tipo(mt_TipoTrabajo.GENERAL).build());
        }
        tipos.olvidar();
        producto = productos.save(TBProductos.builder().nombre("REP Producto").build());
        productoCategoria.save(new mt_ProductoCategoria(producto.getId(), categoria.getId()));
        cliente = clientes.save(Cliente.builder().nombre("REP Cliente").cif("REPCIF001").build());
    }

    @AfterEach
    void limpiar() {
        String suyas = "SELECT id FROM modulotareas_tareas WHERE cliente_id = " + cliente.getId();
        jdbc.update("DELETE FROM modulotareas_tramos_tiempo WHERE usuario_id IN (?, ?)", ana.getId(), luis.getId());
        jdbc.update("DELETE FROM modulotareas_tarea_repetitiva WHERE cliente_id = ?", cliente.getId());
        for (String tabla : new String[]{"modulotareas_notificaciones", "modulotareas_tarea_historial"}) {
            jdbc.update("DELETE FROM " + tabla + " WHERE tarea_id IN (" + suyas + ")");
        }
        jdbc.update("DELETE FROM modulotareas_tareas WHERE cliente_id = ?", cliente.getId());
        servicios.deleteAll(contratados);
        productoCategoria.deleteById(new mt_ProductoCategoria.Clave(producto.getId(), categoria.getId()));
        productos.delete(producto);
        clientes.delete(cliente);
        jdbc.update("DELETE FROM modulotareas_tipo_trabajo WHERE categoria_id = ?", categoria.getId());
        jdbc.update("DELETE FROM modulotareas_categorias_subcategorias WHERE categoria_id = ?", categoria.getId());
        categorias.deleteById(categoria.getId());
        subcategorias.deleteAll(List.of(llamadas, revision, puntual));
        usuarios.deleteAll(List.of(ana, luis));
        estados.deleteAll(propios);
        tipos.olvidar();
    }

    private Servicio contratar(LocalDate fin) {
        Servicio s = servicios.save(Servicio.builder().cliente(cliente).idProducto(producto.getId())
                .fechaInicioServicio(Date.valueOf(LocalDate.now().minusYears(1))).fechaFinServicio(Date.valueOf(fin)).build());
        contratados.add(s);
        return s;
    }

    private List<TareaDTO> delCliente() {
        return tareaService.obtenerPorCliente(cliente.getId());
    }

    @Test
    void un_servicio_vigente_abre_las_tareas_repetitivas_de_su_categoria_una_sola_vez() {
        contratar(LocalDate.now().minusDays(1));
        repetitivas.sincronizar();
        assertThat(delCliente()).as("un servicio terminado no abre nada").isEmpty();

        contratar(LocalDate.now().plusYears(1));
        repetitivas.sincronizar();
        repetitivas.sincronizar();

        assertThat(delCliente()).extracting(TareaDTO::getTitulo)
                .containsExactlyInAnyOrder("REP Llamadas · REP Cliente", "REP Revisión · REP Cliente");
        assertThat(delCliente()).allSatisfy(t -> assertThat(t.getUsuarioAsignadoId()).isNull());
    }

    @Test
    void en_una_compartida_cada_persona_recibe_su_tiempo_del_mes_ademas_del_de_todos() {
        contratar(LocalDate.now().plusYears(1));
        repetitivas.sincronizar();
        Long id = actividades.obtener(ana.getId(), categoria.getId(), llamadas.getId(), cliente.getId()).getId();
        LocalDateTime mes = LocalDate.now().withDayOfMonth(1).atStartOfDay();
        tramo(id, ana, mes, mes.plusMinutes(10));
        tramo(id, luis, mes.plusHours(1), mes.plusHours(1).plusMinutes(5));
        tramo(id, ana, mes.minusMonths(1), mes.minusMonths(1).plusMinutes(30));

        assertThat(tareaService.obtenerPorUsuario(ana.getId())).filteredOn(t -> t.getId().equals(id))
                .singleElement().satisfies(t -> {
                    assertThat(t.getTiempoCronometroMesPropioSegundos()).isEqualTo(600);
                    assertThat(t.getTiempoCronometroMesSegundos()).isEqualTo(900);
                    assertThat(t.getTiempoCronometroSegundos()).isEqualTo(2700);
                });
        assertThat(tareaService.obtenerPorUsuario(luis.getId())).filteredOn(t -> t.getId().equals(id))
                .singleElement().satisfies(t -> assertThat(t.getTiempoCronometroMesPropioSegundos()).isEqualTo(300));
    }

    @Test
    void para_ordenar_por_mas_usadas_cada_persona_recibe_su_tiempo_de_los_ultimos_30_dias() {
        contratar(LocalDate.now().plusYears(1));
        repetitivas.sincronizar();
        Long id = actividades.obtener(ana.getId(), categoria.getId(), llamadas.getId(), cliente.getId()).getId();
        LocalDateTime ahora = LocalDateTime.now();
        tramo(id, ana, ahora.minusDays(2), ahora.minusDays(2).plusMinutes(10));
        tramo(id, ana, ahora.minusDays(40), ahora.minusDays(40).plusMinutes(30));
        tramo(id, luis, ahora.minusDays(1), ahora.minusDays(1).plusMinutes(5));

        assertThat(tareaService.obtenerPorUsuario(ana.getId())).filteredOn(t -> t.getId().equals(id))
                .singleElement().satisfies(t -> assertThat(t.getTiempoCronometroPropio30DiasSegundos()).isEqualTo(600));
    }

    private void tramo(Long tareaId, Usuario usuario, LocalDateTime inicio, LocalDateTime fin) {
        tramos.save(mt_TareaTramo.builder().tarea(tareasRepo.getReferenceById(tareaId)).usuario(usuario).inicio(inicio).fin(fin).build());
    }

    @Test
    void las_compartidas_las_ven_y_las_cronometran_todos_sin_cambiar_su_estado() {
        contratar(LocalDate.now().plusYears(1));
        repetitivas.sincronizar();
        TareaDTO compartida = actividades.obtener(ana.getId(), categoria.getId(), llamadas.getId(), cliente.getId());
        assertThat(compartida.getUsuarioAsignadoId()).as("no se crea una copia propia").isNull();

        TiempoDTO.Estado deAna = tiempo.iniciar(compartida.getId(), ana.getId());
        assertThat(deAna.getTareaId()).isEqualTo(compartida.getId());
        assertThat(tareaService.obtenerPorUsuario(luis.getId())).filteredOn(t -> t.getId().equals(compartida.getId()))
                .singleElement().satisfies(t -> {
                    assertThat(t.getCronometroActivo()).as("en su lista no corre: es el de Ana").isFalse();
                    assertThat(t.getEstadoId()).isEqualTo(compartida.getEstadoId());
                });

        tiempo.iniciar(compartida.getId(), luis.getId());
        tiempo.pausar(ana.getId());
        assertThat(tareaService.obtenerPorUsuario(luis.getId())).filteredOn(t -> t.getId().equals(compartida.getId()))
                .singleElement().satisfies(t -> assertThat(t.getCronometroActivo()).isTrue());
    }

    @Test
    void una_categoria_interna_abre_una_sola_tarea_para_todos_y_no_admite_persona() {
        mt_SubCategoria reuniones = subcategorias.save(mt_SubCategoria.builder().nombre("REP Reuniones").codigo("REPREU").activo(true).build());
        mt_Categoria interna = categorias.save(mt_Categoria.builder().nombre("REP Internas").codigo("GEN").activo(true)
                .subcategorias(new ArrayList<>(List.of(reuniones))).build());
        tiposRepo.save(mt_TipoTrabajo.builder().categoriaId(interna.getId()).subcategoriaId(reuniones.getId()).tipo(mt_TipoTrabajo.GENERAL).build());
        tipos.olvidar();
        String suyas = "SELECT id FROM modulotareas_tareas WHERE categoria_id = " + interna.getId();
        try {
            repetitivas.sincronizar();
            repetitivas.sincronizar();

            TareaDTO deAna = actividades.obtener(ana.getId(), interna.getId(), reuniones.getId(), null);
            assertThat(deAna.getTitulo()).isEqualTo("REP Reuniones · General");
            assertThat(deAna.getUsuarioAsignadoId()).isNull();
            assertThat(deAna.getActividadInterna()).isTrue();
            assertThat(actividades.obtener(luis.getId(), interna.getId(), reuniones.getId(), null).getId()).isEqualTo(deAna.getId());
            assertThat(tareaService.obtenerPorUsuario(luis.getId())).extracting(TareaDTO::getId).contains(deAna.getId());
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM modulotareas_tareas WHERE categoria_id = ?", Integer.class, interna.getId()))
                    .isEqualTo(1);

            TareaDTO aMano = new TareaDTO();
            aMano.setTitulo("Otra reunión");
            aMano.setCategoriaId(interna.getId());
            aMano.setSubcategoriaId(reuniones.getId());
            aMano.setUsuarioAsignadoId(ana.getId());
            aMano.setUsuarioCreadorId(ana.getId());
            assertThatThrownBy(() -> tareaService.crear(aMano)).hasMessageContaining("abierta para todos");

            deAna.setUsuarioAsignadoId(luis.getId());
            deAna.setUsuarioAccionId(ana.getId());
            assertThat(tareaService.actualizar(deAna.getId(), deAna).getUsuarioAsignadoId()).as("no se asigna a nadie").isNull();
        } finally {
            jdbc.update("DELETE FROM modulotareas_tarea_repetitiva WHERE categoria_id = ?", interna.getId());
            for (String tabla : new String[]{"modulotareas_notificaciones", "modulotareas_tarea_historial"}) {
                jdbc.update("DELETE FROM " + tabla + " WHERE tarea_id IN (" + suyas + ")");
            }
            jdbc.update("DELETE FROM modulotareas_tareas WHERE categoria_id = ?", interna.getId());
            jdbc.update("DELETE FROM modulotareas_tipo_trabajo WHERE categoria_id = ?", interna.getId());
            jdbc.update("DELETE FROM modulotareas_categorias_subcategorias WHERE categoria_id = ?", interna.getId());
            categorias.deleteById(interna.getId());
            subcategorias.delete(reuniones);
        }
    }

    @Test
    void el_trabajo_continuo_de_un_cliente_tampoco_se_asigna_ni_se_duplica_a_mano() {
        contratar(LocalDate.now().plusYears(1));
        repetitivas.sincronizar();
        TareaDTO compartida = actividades.obtener(ana.getId(), categoria.getId(), llamadas.getId(), cliente.getId());

        TareaDTO aMano = new TareaDTO();
        aMano.setTitulo("Otras llamadas");
        aMano.setCategoriaId(categoria.getId());
        aMano.setSubcategoriaId(llamadas.getId());
        aMano.setClienteRelacionadoId(cliente.getId());
        aMano.setUsuarioAsignadoId(ana.getId());
        aMano.setUsuarioCreadorId(ana.getId());
        assertThatThrownBy(() -> tareaService.crear(aMano)).hasMessageContaining("de REP Cliente ya está en Trabajo continuo");

        compartida.setUsuarioAsignadoId(luis.getId());
        compartida.setUsuarioAccionId(ana.getId());
        assertThat(tareaService.actualizar(compartida.getId(), compartida).getUsuarioAsignadoId()).isNull();

        aMano.setSubcategoriaId(puntual.getId());
        assertThat(tareaService.crear(aMano).getUsuarioAsignadoId()).as("lo específico sí se asigna").isEqualTo(ana.getId());
    }

    @Test
    void asociarle_una_persona_no_la_duplica_y_si_se_elimina_vuelve_a_crearse() {
        contratar(LocalDate.now().plusYears(1));
        repetitivas.sincronizar();
        Long id = actividades.obtener(ana.getId(), categoria.getId(), llamadas.getId(), cliente.getId()).getId();
        jdbc.update("UPDATE modulotareas_tareas SET usuario_asignado_id = ? WHERE id = ?", ana.getId(), id);

        repetitivas.sincronizar();
        assertThat(delCliente()).hasSize(2);
        assertThat(tareaService.obtenerPorUsuario(luis.getId())).extracting(TareaDTO::getId).doesNotContain(id);

        // En la base real la fila de constancia se borra con la tarea (ON DELETE CASCADE); la de pruebas no declara esa clave
        tareaService.eliminar(id);
        jdbc.update("DELETE FROM modulotareas_tarea_repetitiva WHERE tarea_id = ?", id);
        repetitivas.sincronizar();
        assertThat(delCliente()).hasSize(2).extracting(TareaDTO::getId).doesNotContain(id);
    }
}
