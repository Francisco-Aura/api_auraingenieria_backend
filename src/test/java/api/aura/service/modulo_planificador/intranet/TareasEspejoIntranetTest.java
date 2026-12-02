package api.aura.service.modulo_planificador.intranet;

import api.aura.config.UsuarioPlanificadorHolder;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_planificador.pl_Presupuesto;
import api.aura.entity.modulo_planificador.pl_Propuesta;
import api.aura.entity.modulo_planificador.pl_Proyecto;
import api.aura.entity.modulo_planificador.pl_ProyectoComercial;
import api.aura.entity.modulo_planificador.pl_TareaProyecto;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_planificador.pl_PresupuestoRepository;
import api.aura.repository.modulo_planificador.pl_PropuestaRepository;
import api.aura.repository.modulo_planificador.pl_ProyectoComercialRepository;
import api.aura.repository.modulo_planificador.pl_ProyectoRepository;
import api.aura.repository.modulo_planificador.pl_TareaProyectoRepository;
import api.aura.service.modulo_tareas.TareaEspejoService;
import api.aura.service.modulo_tareas.TareaEspejoService.Datos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Qué se le pide a la gestión de tareas por cada proyecto: sus tareas, su cliente y quién hace cada una. */
class TareasEspejoIntranetTest {

    private final pl_ProyectoRepository proyectos = mock(pl_ProyectoRepository.class);
    private final pl_TareaProyectoRepository tareas = mock(pl_TareaProyectoRepository.class);
    private final pl_PropuestaRepository propuestas = mock(pl_PropuestaRepository.class);
    private final pl_PresupuestoRepository presupuestos = mock(pl_PresupuestoRepository.class);
    private final pl_ProyectoComercialRepository comerciales = mock(pl_ProyectoComercialRepository.class);
    private final UsuarioRepository usuarios = mock(UsuarioRepository.class);
    private final TareaEspejoService espejo = mock(TareaEspejoService.class);
    private final TareasEspejoIntranet puente = new TareasEspejoIntranet(proyectos, tareas, propuestas, presupuestos, comerciales, usuarios, espejo);

    private pl_Proyecto proyecto;

    @BeforeEach
    void preparar() {
        proyecto = new pl_Proyecto();
        proyecto.setId("p1");
        proyecto.setNombre("Nave Lorca");
        when(proyectos.findById("p1")).thenReturn(Optional.of(proyecto));
    }

    @AfterEach
    void limpiar() {
        UsuarioPlanificadorHolder.clear();
    }

    private static pl_TareaProyecto tarea(String id, int posicion, String departamento) {
        pl_TareaProyecto t = new pl_TareaProyecto();
        t.setId(id);
        t.setNombre("Tarea " + id);
        t.setFase("FASE 3 — Proyecto técnico");
        t.setDepartamento(departamento);
        t.setPosicion(posicion);
        t.setInicio(LocalDate.of(2030, 3, 4));
        t.setFin(LocalDate.of(2030, 3, 8));
        return t;
    }

    private List<Datos> pedido() {
        ArgumentCaptor<List<Datos>> datos = ArgumentCaptor.forClass(List.class);
        verify(espejo).sincronizar(eq("p1"), any(), datos.capture());
        return datos.getValue();
    }

    private static Usuario usuario(int id) {
        return Usuario.builder().id(id).build();
    }

    @Test
    void manda_las_tareas_del_proyecto_por_orden_con_el_nombre_del_proyecto() {
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(tarea("b", 1, ""), tarea("a", 0, "")));

        puente.sincronizar("p1");

        verify(espejo).sincronizar(eq("p1"), eq("Nave Lorca"), any());
        assertThat(pedido()).extracting(Datos::tareaProyectoId).containsExactly("a", "b");
        assertThat(pedido().get(0).titulo()).isEqualTo("Nave Lorca: Tarea a");
    }

    @Test
    void un_proyecto_que_ya_no_existe_o_esta_eliminado_pide_retirar_todas_sus_copias() {
        puente.sincronizar("nada");
        verify(espejo).sincronizar("nada", null, List.of());

        proyecto.setEliminadoEl(LocalDateTime.now());
        puente.sincronizar("p1");
        verify(espejo).sincronizar("p1", null, List.of());
    }

    @Test
    void con_una_sola_persona_en_el_grupo_se_le_asigna() {
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(tarea("a", 0, "INGENIERÍA")));
        when(usuarios.findByGrupo("ingenieria")).thenReturn(List.of(usuario(5)));

        puente.sincronizar("p1");

        assertThat(pedido().get(0).asignadoId()).isEqualTo(5);
    }

    @Test
    void con_varias_personas_o_ninguna_queda_sin_asignar() {
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(tarea("a", 0, "ADMINISTRACIÓN"), tarea("b", 1, "COORDINACIÓN"), tarea("c", 2, "")));
        when(usuarios.findByGrupo("administracion")).thenReturn(List.of(usuario(6), usuario(7)));
        when(usuarios.findByGrupo("coordinacion")).thenReturn(List.of());

        puente.sincronizar("p1");

        assertThat(pedido()).extracting(Datos::asignadoId).containsOnlyNulls();
    }

    @Test
    void un_departamento_con_dos_grupos_cuenta_a_las_personas_de_los_dos() {
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(tarea("a", 0, "ADMINISTRACIÓN/COORDINACIÓN")));
        when(usuarios.findByGrupo("administracion")).thenReturn(List.of(usuario(6)));
        when(usuarios.findByGrupo("coordinacion")).thenReturn(List.of(usuario(8)));

        puente.sincronizar("p1");
        assertThat(pedido().get(0).asignadoId()).isNull();
    }

    @Test
    void la_misma_persona_en_los_dos_grupos_es_una_sola() {
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(tarea("a", 0, "ADMINISTRACIÓN/COORDINACIÓN")));
        when(usuarios.findByGrupo("administracion")).thenReturn(List.of(usuario(6)));
        when(usuarios.findByGrupo("coordinacion")).thenReturn(List.of(usuario(6)));

        puente.sincronizar("p1");
        assertThat(pedido().get(0).asignadoId()).isEqualTo(6);
    }

    @Test
    void el_creador_es_quien_hace_la_peticion() {
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(tarea("a", 0, "")));
        UsuarioPlanificadorHolder.set(new UsuarioPlanificadorHolder.Usuario("Ana", 7, 3));

        puente.sincronizar("p1");

        assertThat(pedido().get(0).creadorId()).isEqualTo(7);
    }

    @Test
    void sin_identificar_a_nadie_no_hay_creador() {
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(tarea("a", 0, "")));

        puente.sincronizar("p1");

        assertThat(pedido().get(0).creadorId()).isNull();
    }

    // ------------------------------------------------------------------ cliente

    private void propuestaConCliente(Integer clienteId, String comercialId, String clienteNombre) {
        proyecto.setPropuestaId("pr1");
        pl_Propuesta propuesta = new pl_Propuesta();
        propuesta.setPresupuestoId("pe1");
        when(propuestas.findById("pr1")).thenReturn(Optional.of(propuesta));
        pl_Presupuesto presupuesto = new pl_Presupuesto();
        presupuesto.setClienteId(clienteId);
        presupuesto.setProyectoId(comercialId);
        when(presupuestos.findById("pe1")).thenReturn(Optional.of(presupuesto));
        if (!comercialId.isEmpty()) {
            pl_ProyectoComercial comercial = new pl_ProyectoComercial();
            comercial.setClienteNombre(clienteNombre);
            when(comerciales.findById(comercialId)).thenReturn(Optional.of(comercial));
        }
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(tarea("a", 0, "")));
    }

    @Test
    void el_cliente_viene_de_la_propuesta_de_la_que_sale_el_proyecto() {
        propuestaConCliente(12, "co1", "TIKI TAKA S.L.");

        puente.sincronizar("p1");

        assertThat(pedido().get(0).clienteId()).isEqualTo(12);
        assertThat(pedido().get(0).clientePotencial()).isEqualTo("TIKI TAKA S.L.");
    }

    @Test
    void un_cliente_potencial_solo_tiene_nombre() {
        propuestaConCliente(null, "co1", "Nuevo Cliente");

        puente.sincronizar("p1");

        assertThat(pedido().get(0).clienteId()).isNull();
        assertThat(pedido().get(0).clientePotencial()).isEqualTo("Nuevo Cliente");
    }

    @Test
    void sin_propuesta_el_cliente_es_la_empresa_del_contrato() {
        proyecto.setPartesContrato(Map.<String, Object>of("empresa", "  Naves del Sur S.L. "));
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(tarea("a", 0, "")));

        puente.sincronizar("p1");

        assertThat(pedido().get(0).clienteId()).isNull();
        assertThat(pedido().get(0).clientePotencial()).isEqualTo("Naves del Sur S.L.");
    }

    @Test
    void sin_nada_de_cliente_no_se_inventa_ninguno() {
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(tarea("a", 0, "")));

        puente.sincronizar("p1");

        assertThat(pedido().get(0).clienteId()).isNull();
        assertThat(pedido().get(0).clientePotencial()).isNull();
    }
}
