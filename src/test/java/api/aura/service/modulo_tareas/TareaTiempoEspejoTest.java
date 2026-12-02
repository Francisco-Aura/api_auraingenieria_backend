package api.aura.service.modulo_tareas;

import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaEstado;
import api.aura.entity.modulo_tareas.mt_TareaTramo;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_TareaEstadoRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Cronometrar una tarea de un proyecto del Planificador no cambia su estado: lo decide el Planificador. */
class TareaTiempoEspejoTest {

    private final mt_TareaTramoRepository tramos = mock(mt_TareaTramoRepository.class);
    private final mt_TareaRepository tareas = mock(mt_TareaRepository.class);
    private final mt_TareaEstadoRepository estados = mock(mt_TareaEstadoRepository.class);
    private final UsuarioRepository usuarios = mock(UsuarioRepository.class);
    private final TareaService tareaService = mock(TareaService.class);
    private final TareaTiempoService servicio = new TareaTiempoService(tramos, tareas, estados, usuarios, tareaService);

    private final mt_TareaEstado enCurso = mt_TareaEstado.builder().id(2L).nombre("En curso").estadoFinal(false).cuentaTiempo(true).esBloqueo(false).orden(2).build();
    private final mt_TareaEstado pendiente = mt_TareaEstado.builder().id(1L).nombre("Pendiente").estadoFinal(false).cuentaTiempo(false).esBloqueo(false).orden(1).build();

    @BeforeEach
    void preparar() {
        when(usuarios.getReferenceById(7)).thenReturn(Usuario.builder().id(7).build());
        when(estados.findByCuentaTiempoTrueAndEstadoFinalFalseOrderByOrdenAsc()).thenReturn(List.of(enCurso));
        when(tramos.ultimosCerrados(any(), any())).thenReturn(List.of());
        when(tramos.solapados(any(), any(), any())).thenReturn(List.of());
    }

    private mt_Tarea tarea(Long id, String tareaProyectoId) {
        mt_Tarea t = mt_Tarea.builder().id(id).titulo("Tarea " + id).estado(pendiente).tareaProyectoId(tareaProyectoId)
                .usuarioAsignado(Usuario.builder().id(7).build()).build();
        when(tareas.findById(id)).thenReturn(Optional.of(t));
        return t;
    }

    @Test
    void en_una_tarea_normal_empezar_la_pone_en_curso() {
        tarea(10L, null);

        servicio.iniciar(10L, 7);

        verify(tareaService).cambiarEstado(org.mockito.ArgumentMatchers.eq(10L), any());
        verify(tramos).save(any(mt_TareaTramo.class));
    }

    @Test
    void en_la_copia_de_una_tarea_del_planificador_empezar_cuenta_el_tiempo_sin_tocar_el_estado() {
        mt_Tarea copia = tarea(11L, "t1");

        servicio.iniciar(11L, 7);

        verify(tareaService, never()).cambiarEstado(any(), any());
        verify(tramos).save(any(mt_TareaTramo.class));
        org.assertj.core.api.Assertions.assertThat(copia.getEstado()).isSameAs(pendiente);
    }
}
