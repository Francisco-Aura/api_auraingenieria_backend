package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.CambioEstadoRequest;
import api.aura.dto.modulo_tareas.TareaDTO;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_Categoria;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaEstado;
import api.aura.repository.ClienteRepository;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.AdjuntoRepository;
import api.aura.repository.modulo_tareas.mt_CategoriaRepository;
import api.aura.repository.modulo_tareas.mt_SubCategoriaRepository;
import api.aura.repository.modulo_tareas.mt_TareaEstadoRepository;
import api.aura.repository.modulo_tareas.mt_TareaHistorialRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** La copia de una tarea del Planificador solo se cambia en lo propio de la gestión de tareas; el resto, en el Planificador. */
class TareaProyectoSoloLecturaTest {

    private final mt_TareaRepository tareas = mock(mt_TareaRepository.class);
    private final mt_TareaEstadoRepository estados = mock(mt_TareaEstadoRepository.class);
    private final UsuarioRepository usuarios = mock(UsuarioRepository.class);
    private final mt_TareaHistorialRepository historial = mock(mt_TareaHistorialRepository.class);
    private final TareaNotificacionService notificaciones = mock(TareaNotificacionService.class);
    private final mt_CategoriaRepository categorias = mock(mt_CategoriaRepository.class);
    private final TareaService servicio = new TareaService(tareas, estados, categorias, mock(mt_SubCategoriaRepository.class), usuarios,
            mock(ClienteRepository.class), notificaciones, mock(TareaComentarioService.class), historial, mock(AdjuntoRepository.class),
            mock(FileStorageService.class), mock(mt_TareaTramoRepository.class));

    private final mt_TareaEstado pendiente = mt_TareaEstado.builder().id(1L).nombre("Pendiente").estadoFinal(false).cuentaTiempo(false).esBloqueo(false).orden(1).build();
    private final mt_TareaEstado enProgreso = mt_TareaEstado.builder().id(2L).nombre("En Progreso").estadoFinal(false).cuentaTiempo(true).esBloqueo(false).orden(2).build();
    private final mt_Categoria fv = mt_Categoria.builder().id(10L).codigo("FV").nombre("Fotovoltaicas").activo(true).build();

    private mt_Tarea copia() {
        mt_Tarea t = mt_Tarea.builder().id(40L).titulo("Nave: Redactar proyecto").descripcion("FASE 3").prioridad(2).estado(pendiente)
                .fechaVencimiento(LocalDateTime.of(2030, 3, 8, 23, 59)).categoria(fv)
                .proyectoId("p1").proyectoNombre("Nave").tareaProyectoId("t1").build();
        when(tareas.findById(40L)).thenReturn(Optional.of(t));
        when(tareas.save(any(mt_Tarea.class))).thenAnswer(inv -> inv.getArgument(0));
        return t;
    }

    @Test
    void no_se_puede_cambiar_su_estado_desde_aqui() {
        copia();
        when(estados.findById(2L)).thenReturn(Optional.of(enProgreso));
        CambioEstadoRequest request = new CambioEstadoRequest();
        request.setEstadoId(2L);
        request.setUsuarioAccionId(5);

        assertThatThrownBy(() -> servicio.cambiarEstado(40L, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Planificador");
        verify(tareas, never()).save(any());
        verify(historial, never()).save(any());
    }

    @Test
    void no_se_puede_eliminar_desde_aqui() {
        copia();

        assertThatThrownBy(() -> servicio.eliminar(40L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Nave")
                .hasMessageContaining("Planificador");
        verify(tareas, never()).deleteById(any());
    }

    @Test
    void una_tarea_normal_se_elimina_como_siempre() {
        mt_Tarea normal = mt_Tarea.builder().id(41L).titulo("Visita").prioridad(2).estado(pendiente).build();
        when(tareas.findById(41L)).thenReturn(Optional.of(normal));

        servicio.eliminar(41L);

        verify(tareas).deleteById(41L);
    }

    @Test
    void la_sincronizacion_si_puede_eliminarla() {
        copia();

        servicio.eliminarDeProyecto(40L);

        verify(tareas).deleteById(40L);
    }

    @Test
    void al_editarla_solo_cambian_quien_la_hace_la_prioridad_los_avisos_y_fijarla() {
        mt_Tarea t = copia();
        Usuario nuevo = Usuario.builder().id(8).nombre("Luis").build();
        when(usuarios.findById(8)).thenReturn(Optional.of(nuevo));
        TareaDTO dto = TareaDTO.builder().titulo("Otro título").descripcion("Otra").prioridad(3).notificar(true).fijada(true)
                .usuarioAsignadoId(8).categoriaId(99L).clienteRelacionadoId(77)
                .fechaVencimiento(LocalDateTime.of(2031, 1, 1, 0, 0)).usuarioAccionId(8).build();

        servicio.actualizar(40L, dto);

        assertThat(t.getTitulo()).isEqualTo("Nave: Redactar proyecto");
        assertThat(t.getDescripcion()).isEqualTo("FASE 3");
        assertThat(t.getFechaVencimiento()).isEqualTo(LocalDateTime.of(2030, 3, 8, 23, 59));
        assertThat(t.getCategoria()).isSameAs(fv);
        assertThat(t.getClienteRelacionado()).isNull();
        assertThat(t.getPrioridad()).isEqualTo(3);
        assertThat(t.getNotificar()).isTrue();
        assertThat(t.getFijada()).isTrue();
        assertThat(t.getUsuarioAsignado()).isSameAs(nuevo);
        assertThat(t.getTareaProyectoId()).isEqualTo("t1");
    }

    @Test
    void en_la_pantalla_se_ve_de_que_proyecto_es() {
        copia();

        TareaDTO dto = servicio.obtenerPorId(40L);

        assertThat(dto.getProyectoId()).isEqualTo("p1");
        assertThat(dto.getProyectoNombre()).isEqualTo("Nave");
        assertThat(dto.getTareaProyectoId()).isEqualTo("t1");
    }

    @Test
    void la_copia_nace_sin_avisos_y_con_su_historial() {
        when(estados.findByEstadoFinalFalseOrderByOrdenAsc()).thenReturn(java.util.List.of(pendiente, enProgreso));
        when(tareas.save(any(mt_Tarea.class))).thenAnswer(inv -> {
            mt_Tarea t = inv.getArgument(0);
            t.setId(50L);
            return t;
        });
        mt_Tarea nueva = mt_Tarea.builder().titulo("Nave: Tarea").prioridad(2).proyectoId("p1").tareaProyectoId("t1").build();

        mt_Tarea guardada = servicio.crearDeProyecto(nueva);

        assertThat(guardada.getEstado()).isSameAs(pendiente);
        verify(historial).save(any());
        verify(notificaciones, never()).notificarAsignacion(any(), any());
    }

    @Test
    void su_estado_cambia_con_historial_y_sin_avisos() {
        mt_Tarea t = copia();
        when(historial.findTopByTarea_IdOrderByFechaInicioDescIdDesc(40L)).thenReturn(Optional.empty());

        servicio.cambiarEstadoDeProyecto(t, enProgreso, null);

        assertThat(t.getEstado()).isSameAs(enProgreso);
        assertThat(t.getFechaInicioProgreso()).isNotNull();
        verify(historial).save(any());
        verify(notificaciones, never()).notificarCambioEstado(any(), any(), any());
        verify(tareas).save(t);
    }
}
