package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.TareaDTO;
import api.aura.entity.Usuario;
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

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Una tarea completada es el registro de lo que se hizo: no se edita ni se elimina (se reabre con un cambio de estado). */
class TareaCompletadaInmutableTest {

    private final mt_TareaRepository tareas = mock(mt_TareaRepository.class);
    private final mt_TareaHistorialRepository historial = mock(mt_TareaHistorialRepository.class);
    private final TareaNotificacionService notificaciones = mock(TareaNotificacionService.class);
    private final TareaService servicio = new TareaService(tareas, mock(mt_TareaEstadoRepository.class),
            mock(mt_CategoriaRepository.class), mock(mt_SubCategoriaRepository.class), mock(UsuarioRepository.class),
            mock(ClienteRepository.class), notificaciones, mock(TareaComentarioService.class), historial,
            mock(AdjuntoRepository.class), mock(FileStorageService.class), mock(mt_TareaTramoRepository.class));

    private mt_Tarea tareaEn(boolean estadoFinal) {
        mt_TareaEstado estado = mt_TareaEstado.builder().id(estadoFinal ? 9L : 1L).nombre(estadoFinal ? "Completada" : "Pendiente")
                .estadoFinal(estadoFinal).cuentaTiempo(false).esBloqueo(false).build();
        mt_Tarea tarea = mt_Tarea.builder().id(40L).titulo("Visita").prioridad(2).estado(estado)
                .usuarioCreador(Usuario.builder().id(1).nombre("Ana").nivelAcceso(1).build()).build();
        when(tareas.findById(40L)).thenReturn(Optional.of(tarea));
        return tarea;
    }

    @Test
    void una_completada_no_se_edita() {
        tareaEn(true);
        TareaDTO cambios = new TareaDTO();
        cambios.setTitulo("Otro título");

        assertThatThrownBy(() -> servicio.actualizar(40L, cambios))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(TareaService.MENSAJE_COMPLETADA_NO_SE_EDITA);
        verify(tareas, never()).save(any(mt_Tarea.class));
    }

    @Test
    void una_completada_no_se_elimina() {
        tareaEn(true);

        assertThatThrownBy(() -> servicio.eliminar(40L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(TareaService.MENSAJE_COMPLETADA_NO_SE_ELIMINA);
        verify(tareas, never()).deleteById(anyLong());
        verify(historial, never()).deleteByTareaId(anyLong());
    }

    @Test
    void una_tarea_sin_completar_si_se_elimina() {
        tareaEn(false);

        servicio.eliminar(40L);

        verify(tareas).deleteById(40L);
    }
}
