package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.CambioEstadoRequest;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_Categoria;
import api.aura.entity.modulo_tareas.mt_SubCategoria;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** El trabajo general (llamadas, incidencias de telemedida…) perdura: no se completa. El eventual sí. */
class TareaGeneralNoSeCompletaTest {

    private final mt_TareaRepository tareas = mock(mt_TareaRepository.class);
    private final mt_TareaEstadoRepository estados = mock(mt_TareaEstadoRepository.class);
    private final TiposSubcategoria tipos = mock(TiposSubcategoria.class);
    private final TareaService servicio = new TareaService(tareas, estados,
            mock(mt_CategoriaRepository.class), mock(mt_SubCategoriaRepository.class), mock(UsuarioRepository.class),
            mock(ClienteRepository.class), mock(TareaNotificacionService.class), mock(TareaComentarioService.class),
            mock(mt_TareaHistorialRepository.class), mock(AdjuntoRepository.class), mock(FileStorageService.class),
            mock(mt_TareaTramoRepository.class));

    private final mt_TareaEstado pendiente = mt_TareaEstado.builder().id(1L).nombre("Pendiente")
            .estadoFinal(false).cuentaTiempo(false).esBloqueo(false).build();
    private final mt_TareaEstado completada = mt_TareaEstado.builder().id(9L).nombre("Completada")
            .estadoFinal(true).cuentaTiempo(false).esBloqueo(false).build();

    @BeforeEach
    void preparar() {
        ReflectionTestUtils.setField(servicio, "workmeterActivo", true);
        ReflectionTestUtils.setField(servicio, "tiposSubcategoria", tipos);
        when(estados.findById(9L)).thenReturn(Optional.of(completada));
        when(tareas.save(any(mt_Tarea.class))).thenAnswer(i -> i.getArgument(0));
    }

    private void tareaDeSubcategoria(long subcategoriaId, boolean general) {
        mt_Tarea tarea = mt_Tarea.builder().id(40L).titulo("Llamadas · Cliente").prioridad(2).estado(pendiente)
                .categoria(mt_Categoria.builder().id(3L).build())
                .subcategoria(mt_SubCategoria.builder().id(subcategoriaId).build())
                .usuarioAsignado(Usuario.builder().id(7).nombre("Ana").nivelAcceso(3).build())
                .usuarioCreador(Usuario.builder().id(1).nombre("Admin").nivelAcceso(1).build()).build();
        when(tareas.findById(40L)).thenReturn(Optional.of(tarea));
        when(tipos.esGeneral(3L, subcategoriaId)).thenReturn(general);
    }

    private CambioEstadoRequest acompletada() {
        CambioEstadoRequest r = new CambioEstadoRequest();
        r.setEstadoId(9L);
        return r;
    }

    @Test
    void el_trabajo_general_no_se_completa() {
        tareaDeSubcategoria(5L, true);

        assertThatThrownBy(() -> servicio.cambiarEstado(40L, acompletada()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(TareaService.MENSAJE_GENERAL_NO_SE_COMPLETA);
        verify(tareas, never()).save(any(mt_Tarea.class));
    }

    @Test
    void el_trabajo_eventual_si_se_completa() {
        tareaDeSubcategoria(6L, false);

        assertThatCode(() -> servicio.cambiarEstado(40L, acompletada())).doesNotThrowAnyException();
        verify(tareas).save(any(mt_Tarea.class));
    }

    @Test
    void sin_workmeter_no_se_distingue_y_se_completa_como_siempre() {
        ReflectionTestUtils.setField(servicio, "workmeterActivo", false);
        tareaDeSubcategoria(5L, true);

        assertThatCode(() -> servicio.cambiarEstado(40L, acompletada())).doesNotThrowAnyException();
    }
}
