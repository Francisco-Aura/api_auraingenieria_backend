package api.aura.service.modulo_tareas;

import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_SubCategoria;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaEstado;
import api.aura.entity.modulo_tareas.mt_TareaTramo;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_TareaEstadoRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** «Volver a lo anterior»: tras una llamada (una actividad) se vuelve a la última tarea normal. */
class TareaTiempoVolverTest {

    private static final long CAT = 1L;
    private static final long SUB_ACTIVIDAD = 5L;

    private final mt_TareaTramoRepository tramos = mock(mt_TareaTramoRepository.class);
    private final mt_TareaRepository tareas = mock(mt_TareaRepository.class);
    private final mt_TareaEstadoRepository estados = mock(mt_TareaEstadoRepository.class);
    private final UsuarioRepository usuarios = mock(UsuarioRepository.class);
    private final TareaService tareaService = mock(TareaService.class);
    private final TiposSubcategoria tipos = mock(TiposSubcategoria.class);
    private final TareaTiempoService servicio = new TareaTiempoService(tramos, tareas, estados, usuarios, tareaService);

    private final mt_TareaEstado enCurso = mt_TareaEstado.builder().id(2L).nombre("En curso").estadoFinal(false)
            .cuentaTiempo(true).esBloqueo(false).orden(2).build();

    @BeforeEach
    void preparar() {
        ReflectionTestUtils.setField(servicio, "tiposSubcategoria", tipos);
        when(tipos.esGeneral(CAT, SUB_ACTIVIDAD)).thenReturn(true);
        when(usuarios.getReferenceById(7)).thenReturn(Usuario.builder().id(7).build());
        when(tramos.solapados(any(), any(), any())).thenReturn(List.of());
    }

    private mt_Tarea tarea(Long id, boolean actividad) {
        mt_Tarea t = new mt_Tarea();
        t.setId(id);
        t.setTitulo("Tarea " + id);
        t.setEstado(enCurso);
        t.setUsuarioAsignado(Usuario.builder().id(7).build());
        if (actividad) {
            t.setCategoria(api.aura.entity.modulo_tareas.mt_Categoria.builder().id(CAT).nombre("Cat").codigo("C").activo(true).build());
            t.setSubcategoria(mt_SubCategoria.builder().id(SUB_ACTIVIDAD).nombre("Llamadas").activo(true).build());
        }
        when(tareas.findById(id)).thenReturn(Optional.of(t));
        return t;
    }

    private static mt_TareaTramo cerrado(mt_Tarea tarea, int minutosAtras) {
        LocalDateTime fin = LocalDateTime.now().minusMinutes(minutosAtras);
        return mt_TareaTramo.builder().id((long) (100 + minutosAtras)).tarea(tarea).inicio(fin.minusMinutes(5)).fin(fin)
                .cierre(mt_TareaTramo.CIERRE_CAMBIO_TAREA).build();
    }

    @Test
    void tras_una_llamada_vuelve_a_la_ultima_tarea_normal_saltandose_otras_actividades() {
        mt_Tarea facturas = tarea(10L, false);
        mt_Tarea llamadaA = tarea(20L, true);
        mt_Tarea llamadaB = tarea(21L, true);
        mt_TareaTramo corriendo = mt_TareaTramo.builder().id(50L).tarea(llamadaB).inicio(LocalDateTime.now().minusMinutes(2)).build();
        when(tramos.buscarAbierto(7)).thenReturn(Optional.of(corriendo));
        when(tramos.buscarAbiertoBloqueando(7)).thenReturn(Optional.of(corriendo));
        when(tramos.ultimosCerrados(any(), any())).thenReturn(List.of(cerrado(llamadaA, 3), cerrado(facturas, 10)));

        servicio.volver(7);

        assertThat(corriendo.getFin()).as("la llamada se cierra al volver").isNotNull();
        verify(tramos).save(org.mockito.ArgumentMatchers.argThat((mt_TareaTramo t) -> t.getFin() == null && t.getTarea().getId().equals(10L)));
    }

    @Test
    void desde_una_tarea_normal_vuelve_a_la_tarea_distinta_anterior_aunque_sea_una_actividad() {
        mt_Tarea llamada = tarea(20L, true);
        mt_Tarea facturas = tarea(10L, false);
        mt_TareaTramo corriendo = mt_TareaTramo.builder().id(50L).tarea(facturas).inicio(LocalDateTime.now().minusMinutes(2)).build();
        when(tramos.buscarAbierto(7)).thenReturn(Optional.of(corriendo));
        when(tramos.buscarAbiertoBloqueando(7)).thenReturn(Optional.of(corriendo));
        when(tramos.ultimosCerrados(any(), any())).thenReturn(List.of(cerrado(facturas, 4), cerrado(llamada, 8)));

        servicio.volver(7);

        verify(tramos).save(org.mockito.ArgumentMatchers.argThat((mt_TareaTramo t) -> t.getFin() == null && t.getTarea().getId().equals(20L)));
    }

    @Test
    void sin_nada_anterior_avisa() {
        mt_Tarea llamada = tarea(20L, true);
        mt_TareaTramo corriendo = mt_TareaTramo.builder().id(50L).tarea(llamada).inicio(LocalDateTime.now().minusMinutes(2)).build();
        when(tramos.buscarAbierto(7)).thenReturn(Optional.of(corriendo));
        when(tramos.ultimosCerrados(any(), any())).thenReturn(List.of(cerrado(llamada, 5)));

        assertThatThrownBy(() -> servicio.volver(7)).isInstanceOf(IllegalStateException.class);
        verify(tramos, never()).save(any());
    }

    @Test
    void lo_trabajado_hace_mas_de_doce_horas_no_cuenta() {
        mt_Tarea llamada = tarea(20L, true);
        mt_Tarea facturas = tarea(10L, false);
        mt_TareaTramo corriendo = mt_TareaTramo.builder().id(50L).tarea(llamada).inicio(LocalDateTime.now().minusMinutes(2)).build();
        when(tramos.buscarAbierto(7)).thenReturn(Optional.of(corriendo));
        when(tramos.ultimosCerrados(any(), any())).thenReturn(List.of(cerrado(facturas, 13 * 60)));

        assertThatThrownBy(() -> servicio.volver(7)).isInstanceOf(IllegalStateException.class);
    }
}
