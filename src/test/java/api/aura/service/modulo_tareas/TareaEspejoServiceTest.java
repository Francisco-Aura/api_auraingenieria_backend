package api.aura.service.modulo_tareas;

import api.aura.entity.Cliente;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_Categoria;
import api.aura.entity.modulo_tareas.mt_SubCategoria;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaEstado;
import api.aura.repository.ClienteRepository;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.AdjuntoRepository;
import api.aura.repository.modulo_tareas.mt_CategoriaRepository;
import api.aura.repository.modulo_tareas.mt_ComentarioRepository;
import api.aura.repository.modulo_tareas.mt_SubCategoriaRepository;
import api.aura.repository.modulo_tareas.mt_TareaEstadoRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import api.aura.service.modulo_tareas.TareaEspejoService.Datos;
import api.aura.service.modulo_tareas.TareaEspejoService.Resultado;
import api.aura.service.modulo_tareas.TareaEspejoService.Situacion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Las copias de las tareas de un proyecto en la gestión de tareas: se crean una vez, se ponen al día y se retiran sin perder lo registrado. */
class TareaEspejoServiceTest {

    private final mt_TareaRepository tareas = mock(mt_TareaRepository.class);
    private final mt_TareaEstadoRepository estados = mock(mt_TareaEstadoRepository.class);
    private final mt_CategoriaRepository categorias = mock(mt_CategoriaRepository.class);
    private final mt_SubCategoriaRepository subcategorias = mock(mt_SubCategoriaRepository.class);
    private final UsuarioRepository usuarios = mock(UsuarioRepository.class);
    private final ClienteRepository clientes = mock(ClienteRepository.class);
    private final mt_TareaTramoRepository tramos = mock(mt_TareaTramoRepository.class);
    private final mt_ComentarioRepository comentarios = mock(mt_ComentarioRepository.class);
    private final AdjuntoRepository adjuntos = mock(AdjuntoRepository.class);
    private final TareaService tareaService = mock(TareaService.class);
    private final TareaEspejoService servicio = new TareaEspejoService(tareas, estados, categorias, subcategorias, usuarios, clientes,
            tramos, comentarios, adjuntos, tareaService);

    private final mt_TareaEstado pendiente = estado(1L, "Pendiente", false, false, false);
    private final mt_TareaEstado enProgreso = estado(2L, "En Progreso", true, false, false);
    private final mt_TareaEstado bloqueada = estado(3L, "Bloqueada", false, true, false);
    private final mt_TareaEstado completada = estado(4L, "Completada", false, false, true);

    private final mt_SubCategoria proyecto = mt_SubCategoria.builder().id(20L).codigo("PROY").nombre("Proyecto").activo(true).build();
    private final mt_Categoria fv = mt_Categoria.builder().id(10L).codigo("FV").nombre("Fotovoltaicas").activo(true).build();

    private final List<mt_Tarea> guardadas = new ArrayList<>();

    private static mt_TareaEstado estado(Long id, String nombre, boolean cuentaTiempo, boolean bloqueo, boolean fin) {
        return mt_TareaEstado.builder().id(id).nombre(nombre).orden(id.intValue()).cuentaTiempo(cuentaTiempo).esBloqueo(bloqueo).estadoFinal(fin).build();
    }

    @BeforeEach
    void preparar() {
        when(estados.findAllByOrderByOrdenAsc()).thenReturn(List.of(pendiente, enProgreso, bloqueada, completada));
        fv.setSubcategorias(List.of(proyecto));
        proyecto.setCategorias(List.of(fv));
        when(categorias.findByCodigoAndActivoTrue("FV")).thenReturn(Optional.of(fv));
        when(subcategorias.findByCodigoAndActivoTrue("PROY")).thenReturn(Optional.of(proyecto));
        when(tareas.findByProyectoId("p1")).thenReturn(List.of());
        when(tareaService.crearDeProyecto(any(mt_Tarea.class))).thenAnswer(inv -> {
            mt_Tarea t = inv.getArgument(0);
            t.setId(100L + guardadas.size());
            t.setEstado(pendiente);
            guardadas.add(t);
            return t;
        });
    }

    private static Datos datos(String id, Situacion situacion) {
        return new Datos(id, "Nave: Redactar proyecto", "FASE 3\n\nMemoria", LocalDateTime.of(2030, 3, 4, 0, 0), LocalDateTime.of(2030, 3, 8, 23, 59),
                situacion, "", null, "FV", "PROY", null, null, null, null);
    }

    private mt_Tarea copia(Long id, String tareaProyecto) {
        mt_Tarea t = mt_Tarea.builder().id(id).titulo("Nave: Redactar proyecto").descripcion("FASE 3\n\nMemoria")
                .fechaInicio(LocalDateTime.of(2030, 3, 4, 0, 0)).fechaVencimiento(LocalDateTime.of(2030, 3, 8, 23, 59))
                .proyectoId("p1").proyectoNombre("Nave").tareaProyectoId(tareaProyecto).estado(pendiente)
                .categoria(fv).subcategoria(proyecto).build();
        return t;
    }

    // ------------------------------------------------------------------ crear

    @Test
    void crea_una_copia_por_cada_tarea_con_sus_datos() {
        Resultado r = servicio.sincronizar("p1", "Nave", List.of(datos("a", Situacion.PENDIENTE), datos("b", Situacion.PENDIENTE)));

        assertThat(r).isEqualTo(new Resultado(2, 0, 0, 0));
        assertThat(guardadas).hasSize(2);
        mt_Tarea t = guardadas.get(0);
        assertThat(t.getTitulo()).isEqualTo("Nave: Redactar proyecto");
        assertThat(t.getDescripcion()).isEqualTo("FASE 3\n\nMemoria");
        assertThat(t.getFechaInicio()).isEqualTo(LocalDateTime.of(2030, 3, 4, 0, 0));
        assertThat(t.getFechaVencimiento()).isEqualTo(LocalDateTime.of(2030, 3, 8, 23, 59));
        assertThat(t.getProyectoId()).isEqualTo("p1");
        assertThat(t.getProyectoNombre()).isEqualTo("Nave");
        assertThat(t.getTareaProyectoId()).isEqualTo("a");
        assertThat(t.getCategoria()).isSameAs(fv);
        assertThat(t.getSubcategoria()).isSameAs(proyecto);
        assertThat(t.getNotificar()).isFalse();
        assertThat(t.getEnviarCorreo()).isFalse();
        // Pendiente es el estado con el que nace: no hace falta cambiarlo
        verify(tareaService, never()).cambiarEstadoDeProyecto(any(), any(), any());
    }

    @Test
    void la_misma_tarea_dos_veces_en_la_lista_es_una_sola_copia() {
        Resultado r = servicio.sincronizar("p1", "Nave", List.of(datos("a", Situacion.PENDIENTE), datos("a", Situacion.PENDIENTE)));

        assertThat(r.creadas()).isEqualTo(1);
        assertThat(guardadas).hasSize(1);
    }

    @Test
    void quien_la_hace_y_quien_la_creo_se_ponen_al_crearla() {
        Usuario asignado = Usuario.builder().id(5).build();
        Usuario creador = Usuario.builder().id(9).build();
        when(usuarios.findById(5)).thenReturn(Optional.of(asignado));
        when(usuarios.findById(9)).thenReturn(Optional.of(creador));
        Datos d = new Datos("a", "T", "", null, null, Situacion.PENDIENTE, "", null, null, null, null, null, 5, 9);

        servicio.sincronizar("p1", "Nave", List.of(d));

        assertThat(guardadas.get(0).getUsuarioAsignado()).isSameAs(asignado);
        assertThat(guardadas.get(0).getUsuarioCreador()).isSameAs(creador);
    }

    @Test
    void un_creador_que_no_existe_se_ignora() {
        when(usuarios.findById(77)).thenReturn(Optional.empty());
        Datos d = new Datos("a", "T", "", null, null, Situacion.PENDIENTE, "", null, null, null, null, null, null, 77);

        servicio.sincronizar("p1", "Nave", List.of(d));

        assertThat(guardadas.get(0).getUsuarioCreador()).isNull();
    }

    @Test
    void el_titulo_se_recorta_a_lo_que_cabe() {
        Datos d = new Datos("a", "x".repeat(300), "", null, null, Situacion.PENDIENTE, "", null, null, null, null, null, null, null);

        servicio.sincronizar("p1", "Nave", List.of(d));

        assertThat(guardadas.get(0).getTitulo()).hasSize(200).endsWith("…");
    }

    // ------------------------------------------------------------------ estado

    @Test
    void una_tarea_en_curso_nace_pendiente_y_pasa_a_en_curso_por_su_historial() {
        servicio.sincronizar("p1", "Nave", List.of(datos("a", Situacion.EN_CURSO)));

        verify(tareaService).cambiarEstadoDeProyecto(guardadas.get(0), enProgreso, null);
    }

    @Test
    void una_bloqueada_lleva_su_motivo_y_sin_motivo_uno_generico() {
        Datos con = new Datos("a", "T", "", null, null, Situacion.BLOQUEADA, "  Sin visado ", null, null, null, null, null, null, null);
        Datos sin = new Datos("b", "T", "", null, null, Situacion.BLOQUEADA, "", null, null, null, null, null, null, null);

        servicio.sincronizar("p1", "Nave", List.of(con, sin));

        verify(tareaService).cambiarEstadoDeProyecto(guardadas.get(0), bloqueada, "Sin visado");
        verify(tareaService).cambiarEstadoDeProyecto(guardadas.get(1), bloqueada, "Bloqueada en el Planificador");
    }

    @Test
    void una_hecha_pasa_a_completada_con_el_dia_en_que_se_termino() {
        LocalDateTime dia = LocalDateTime.of(2030, 3, 7, 12, 0);
        Datos d = new Datos("a", "T", "", null, null, Situacion.HECHA, "", dia, null, null, null, null, null, null);
        when(tareaService.crearDeProyecto(any(mt_Tarea.class))).thenAnswer(inv -> {
            mt_Tarea t = inv.getArgument(0);
            t.setId(100L);
            t.setEstado(pendiente);
            guardadas.add(t);
            return t;
        });
        org.mockito.Mockito.doAnswer(inv -> {
            mt_Tarea t = inv.getArgument(0);
            t.setEstado(inv.getArgument(1));
            t.setFechaFinalizacion(LocalDateTime.now());
            return null;
        }).when(tareaService).cambiarEstadoDeProyecto(any(), any(), any());

        servicio.sincronizar("p1", "Nave", List.of(d));

        assertThat(guardadas.get(0).getEstado()).isSameAs(completada);
        assertThat(guardadas.get(0).getFechaFinalizacion()).isEqualTo(dia);
    }

    @Test
    void sin_estado_equivalente_configurado_la_deja_como_esta() {
        when(estados.findAllByOrderByOrdenAsc()).thenReturn(List.of(pendiente));

        servicio.sincronizar("p1", "Nave", List.of(datos("a", Situacion.HECHA)));

        verify(tareaService, never()).cambiarEstadoDeProyecto(any(), any(), any());
        assertThat(guardadas).hasSize(1);
    }

    @Test
    void los_estados_se_reconocen_por_lo_que_hacen_no_por_su_nombre() {
        mt_TareaEstado renombrado = estado(2L, "Trabajando", true, false, false);
        when(estados.findAllByOrderByOrdenAsc()).thenReturn(List.of(pendiente, renombrado, bloqueada, completada));

        servicio.sincronizar("p1", "Nave", List.of(datos("a", Situacion.EN_CURSO)));

        verify(tareaService).cambiarEstadoDeProyecto(guardadas.get(0), renombrado, null);
    }

    // ------------------------------------------------------------------ categoría y cliente

    @Test
    void una_subcategoria_que_no_es_de_la_categoria_no_se_pone() {
        mt_SubCategoria otra = mt_SubCategoria.builder().id(21L).codigo("SWITCH").nombre("Switching").activo(true).categorias(List.of()).build();
        when(subcategorias.findByCodigoAndActivoTrue("SWITCH")).thenReturn(Optional.of(otra));
        Datos d = new Datos("a", "T", "", null, null, Situacion.PENDIENTE, "", null, "FV", "SWITCH", null, null, null, null);

        servicio.sincronizar("p1", "Nave", List.of(d));

        assertThat(guardadas.get(0).getCategoria()).isSameAs(fv);
        assertThat(guardadas.get(0).getSubcategoria()).isNull();
    }

    @Test
    void sin_la_categoria_en_la_base_de_datos_la_copia_se_crea_sin_ella() {
        when(categorias.findByCodigoAndActivoTrue("FV")).thenReturn(Optional.empty());

        servicio.sincronizar("p1", "Nave", List.of(datos("a", Situacion.PENDIENTE)));

        assertThat(guardadas.get(0).getCategoria()).isNull();
        assertThat(guardadas.get(0).getSubcategoria()).isNull();
    }

    @Test
    void un_cliente_de_la_intranet_se_enlaza_y_uno_que_no_existe_pasa_a_nombre_de_cliente_potencial() {
        Cliente cliente = new Cliente();
        cliente.setId(12);
        when(clientes.findById(12)).thenReturn(Optional.of(cliente));
        when(clientes.findById(13)).thenReturn(Optional.empty());
        Datos existente = new Datos("a", "T", "", null, null, Situacion.PENDIENTE, "", null, null, null, 12, "TIKI TAKA", null, null);
        Datos borrado = new Datos("b", "T", "", null, null, Situacion.PENDIENTE, "", null, null, null, 13, " Otro S.L. ", null, null);
        Datos potencial = new Datos("c", "T", "", null, null, Situacion.PENDIENTE, "", null, null, null, null, "Nuevo", null, null);
        Datos ninguno = new Datos("d", "T", "", null, null, Situacion.PENDIENTE, "", null, null, null, null, " ", null, null);

        servicio.sincronizar("p1", "Nave", List.of(existente, borrado, potencial, ninguno));

        assertThat(guardadas.get(0).getClienteRelacionado()).isSameAs(cliente);
        assertThat(guardadas.get(0).getClientePotencialNombre()).isNull();
        assertThat(guardadas.get(1).getClienteRelacionado()).isNull();
        assertThat(guardadas.get(1).getClientePotencialNombre()).isEqualTo("Otro S.L.");
        assertThat(guardadas.get(2).getClientePotencialNombre()).isEqualTo("Nuevo");
        assertThat(guardadas.get(3).getClientePotencialNombre()).isNull();
    }

    // ------------------------------------------------------------------ poner al día

    @Test
    void sin_cambios_no_toca_nada_y_no_crea_otra_copia() {
        mt_Tarea existente = copia(7L, "a");
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(existente));

        Resultado r = servicio.sincronizar("p1", "Nave", List.of(datos("a", Situacion.PENDIENTE)));

        assertThat(r).isEqualTo(new Resultado(0, 0, 0, 0));
        verify(tareaService, never()).crearDeProyecto(any());
        verify(tareas, never()).save(any());
        verify(tareaService, never()).cambiarEstadoDeProyecto(any(), any(), any());
    }

    @Test
    void lo_que_cambia_en_el_planificador_cambia_en_la_copia() {
        mt_Tarea existente = copia(7L, "a");
        existente.setFechaVencimiento(LocalDateTime.of(2030, 3, 6, 23, 59));
        existente.setNotificadoProximoVencimiento(true);
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(existente));
        Datos nuevo = new Datos("a", "Renombrado: Redactar", "FASE 3\n\nOtra", LocalDateTime.of(2030, 3, 5, 0, 0), LocalDateTime.of(2030, 3, 8, 23, 59),
                Situacion.PENDIENTE, "", null, "FV", "PROY", null, null, null, null);

        Resultado r = servicio.sincronizar("p1", "Renombrado", List.of(nuevo));

        assertThat(r).isEqualTo(new Resultado(0, 1, 0, 0));
        assertThat(existente.getTitulo()).isEqualTo("Renombrado: Redactar");
        assertThat(existente.getDescripcion()).isEqualTo("FASE 3\n\nOtra");
        assertThat(existente.getProyectoNombre()).isEqualTo("Renombrado");
        assertThat(existente.getFechaInicio()).isEqualTo(LocalDateTime.of(2030, 3, 5, 0, 0));
        assertThat(existente.getFechaVencimiento()).isEqualTo(LocalDateTime.of(2030, 3, 8, 23, 59));
        assertThat(existente.getNotificadoProximoVencimiento()).isFalse();
        verify(tareas).save(existente);
        verify(tareaService, never()).crearDeProyecto(any());
    }

    @Test
    void al_poner_al_dia_no_cambia_quien_la_hace_ni_el_creador() {
        Usuario yo = Usuario.builder().id(5).build();
        Usuario otra = Usuario.builder().id(8).build();
        mt_Tarea existente = copia(7L, "a");
        existente.setUsuarioAsignado(yo);
        existente.setUsuarioCreador(yo);
        existente.setPrioridad(3);
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(existente));
        when(usuarios.findById(8)).thenReturn(Optional.of(otra));
        Datos d = new Datos("a", "Nave: Redactar proyecto", "FASE 3\n\nMemoria", LocalDateTime.of(2030, 3, 4, 0, 0), LocalDateTime.of(2030, 3, 8, 23, 59),
                Situacion.PENDIENTE, "", null, "FV", "PROY", null, null, 8, 8);

        servicio.sincronizar("p1", "Nave", List.of(d));

        assertThat(existente.getUsuarioAsignado()).isSameAs(yo);
        assertThat(existente.getUsuarioCreador()).isSameAs(yo);
        assertThat(existente.getPrioridad()).isEqualTo(3);
    }

    @Test
    void cuando_cambia_el_estado_en_el_planificador_cambia_en_la_copia() {
        mt_Tarea existente = copia(7L, "a");
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(existente));

        Resultado r = servicio.sincronizar("p1", "Nave", List.of(datos("a", Situacion.EN_CURSO)));

        assertThat(r.actualizadas()).isEqualTo(1);
        verify(tareaService).cambiarEstadoDeProyecto(existente, enProgreso, null);
    }

    @Test
    void las_tareas_normales_del_proyecto_sin_enlace_no_se_tocan() {
        mt_Tarea suelta = copia(7L, null);
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(suelta));

        Resultado r = servicio.sincronizar("p1", "Nave", List.of());

        assertThat(r).isEqualTo(new Resultado(0, 0, 0, 0));
        verify(tareaService, never()).eliminarDeProyecto(any());
        verify(tareas, never()).save(any());
    }

    // ------------------------------------------------------------------ retirar

    @Test
    void la_copia_de_una_tarea_que_ya_no_existe_se_elimina() {
        mt_Tarea existente = copia(7L, "a");
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(existente));

        Resultado r = servicio.sincronizar("p1", "Nave", List.of());

        assertThat(r).isEqualTo(new Resultado(0, 0, 1, 0));
        verify(tareaService).eliminarDeProyecto(7L);
    }

    @Test
    void con_tiempo_cronometrado_la_copia_se_conserva_sin_enlace() {
        mt_Tarea existente = copia(7L, "a");
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(existente));
        when(tramos.existsByTarea_Id(7L)).thenReturn(true);

        Resultado r = servicio.sincronizar("p1", "Nave", List.of());

        assertThat(r).isEqualTo(new Resultado(0, 0, 0, 1));
        verify(tareaService, never()).eliminarDeProyecto(any());
        assertThat(existente.getTareaProyectoId()).isNull();
        assertThat(existente.getProyectoId()).isEqualTo("p1");
        verify(tareas).save(existente);
    }

    @Test
    void con_comentarios_o_archivos_tambien_se_conserva() {
        mt_Tarea conComentarios = copia(7L, "a");
        mt_Tarea conArchivos = copia(8L, "b");
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(conComentarios, conArchivos));
        when(comentarios.existsByTarea_Id(7L)).thenReturn(true);
        when(adjuntos.existsByTarea_Id(8L)).thenReturn(true);

        Resultado r = servicio.sincronizar("p1", "Nave", List.of());

        assertThat(r.conservadas()).isEqualTo(2);
        verify(tareaService, never()).eliminarDeProyecto(any());
    }

    @Test
    void un_proyecto_eliminado_retira_todas_sus_copias() {
        when(tareas.findByProyectoId("p1")).thenReturn(List.of(copia(7L, "a"), copia(8L, "b")));

        Resultado r = servicio.sincronizar("p1", null, List.of());

        assertThat(r.retiradas()).isEqualTo(2);
        verify(tareaService, times(2)).eliminarDeProyecto(any());
        ArgumentCaptor<Long> ids = ArgumentCaptor.forClass(Long.class);
        verify(tareaService, times(2)).eliminarDeProyecto(ids.capture());
        assertThat(ids.getAllValues()).containsExactly(7L, 8L);
        verify(tareaService, never()).crearDeProyecto(any());
    }
}
