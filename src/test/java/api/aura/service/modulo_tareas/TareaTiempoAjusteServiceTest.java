package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.TiempoAjusteDTO;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaAjuste;
import api.aura.entity.modulo_tareas.mt_TareaTramo;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_TareaAjusteRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Ajustes manuales del tiempo: redistribuir conserva el total, añadir no se solapa y el tiempo medido no se borra. */
class TareaTiempoAjusteServiceTest {

    private final mt_TareaTramoRepository tramos = mock(mt_TareaTramoRepository.class);
    private final mt_TareaRepository tareas = mock(mt_TareaRepository.class);
    private final UsuarioRepository usuarios = mock(UsuarioRepository.class);
    private final mt_TareaAjusteRepository ajustes = mock(mt_TareaAjusteRepository.class);
    private final TareaService tareaService = mock(TareaService.class);
    private final TareaTiempoAjusteService servicio = new TareaTiempoAjusteService(tramos, tareas, usuarios, ajustes, tareaService);

    private final LocalDate dia = LocalDate.now().minusDays(2);
    private final Usuario ana = Usuario.builder().id(7).nombre("Ana").build();
    private final mt_Tarea tareaA = tarea(1L);
    private final mt_Tarea tareaB = tarea(2L);
    private final mt_Tarea tareaC = tarea(3L);
    /** Los tramos del usuario: los que se guardan se añaden aquí para ver el estado final. */
    private final List<mt_TareaTramo> guardados = new ArrayList<>();
    private long siguienteId = 100;

    @BeforeEach
    void preparar() {
        when(usuarios.findById(7)).thenReturn(Optional.of(ana));
        when(tramos.solapados(any(), any(), any())).thenAnswer(inv -> {
            LocalDateTime desde = inv.getArgument(1);
            LocalDateTime hasta = inv.getArgument(2);
            return guardados.stream()
                    .filter(t -> t.getInicio().isBefore(hasta) && (t.getFin() == null || t.getFin().isAfter(desde)))
                    .sorted((a, b) -> a.getInicio().compareTo(b.getInicio()))
                    .toList();
        });
        when(tramos.save(any())).thenAnswer(inv -> {
            mt_TareaTramo t = inv.getArgument(0);
            if (t.getId() == null) {
                t.setId(siguienteId++);
            }
            if (!guardados.contains(t)) {
                guardados.add(t);
            }
            return t;
        });
    }

    private mt_Tarea tarea(Long id) {
        mt_Tarea t = new mt_Tarea();
        t.setId(id);
        t.setTitulo("Tarea " + id);
        when(tareas.findById(id)).thenReturn(Optional.of(t));
        return t;
    }

    private LocalDateTime a(int hora, int minuto) {
        return dia.atTime(hora, minuto);
    }

    private mt_TareaTramo tramo(Long id, mt_Tarea tarea, LocalDateTime inicio, LocalDateTime fin) {
        mt_TareaTramo t = mt_TareaTramo.builder().id(id).tarea(tarea).usuario(ana).inicio(inicio).fin(fin)
                .cierre(fin == null ? null : mt_TareaTramo.CIERRE_MANUAL).build();
        guardados.add(t);
        return t;
    }

    private long totalSegundos() {
        LocalDateTime ini = dia.atStartOfDay();
        LocalDateTime fin = ini.plusDays(1);
        return guardados.stream().mapToLong(t -> TareaTiempoService.segundosEn(t, ini, fin, LocalDateTime.now())).sum();
    }

    private long segundosDe(mt_Tarea tarea) {
        LocalDateTime ini = dia.atStartOfDay();
        LocalDateTime fin = ini.plusDays(1);
        return guardados.stream().filter(t -> t.getTarea().getId().equals(tarea.getId()))
                .mapToLong(t -> TareaTiempoService.segundosEn(t, ini, fin, LocalDateTime.now())).sum();
    }

    @Test
    void pasar_minutos_de_un_tramo_lo_parte_y_no_cambia_el_total() {
        mt_TareaTramo origen = tramo(1L, tareaA, a(9, 0), a(10, 0));
        tramo(2L, tareaB, a(10, 0), a(10, 30));
        long antes = totalSegundos();

        TiempoAjusteDTO.Dia resultado = servicio.redistribuir(1, 7, dia, 1L, 2L, 20, "Llamada sin cronómetro");

        assertThat(origen.getFin()).isEqualTo(a(9, 40));
        assertThat(origen.getCierre()).isEqualTo(mt_TareaTramo.CIERRE_AJUSTE);
        assertThat(guardados).hasSize(3);
        mt_TareaTramo nuevo = guardados.get(2);
        assertThat(nuevo.getTarea()).isSameAs(tareaB);
        assertThat(nuevo.getInicio()).isEqualTo(a(9, 40));
        assertThat(nuevo.getFin()).isEqualTo(a(10, 0));
        assertThat(totalSegundos()).isEqualTo(antes);
        assertThat(segundosDe(tareaA)).isEqualTo(40 * 60);
        assertThat(segundosDe(tareaB)).isEqualTo(50 * 60);
        assertThat(resultado.getSegundosTotales()).isEqualTo(antes);

        ArgumentCaptor<mt_TareaAjuste> registro = ArgumentCaptor.forClass(mt_TareaAjuste.class);
        verify(ajustes).save(registro.capture());
        assertThat(registro.getValue().getTipo()).isEqualTo(mt_TareaAjuste.REDISTRIBUIR);
        assertThat(registro.getValue().getAutorId()).isEqualTo(1);
        assertThat(registro.getValue().getUsuarioId()).isEqualTo(7);
        assertThat(registro.getValue().getSegundos()).isEqualTo(20 * 60);
    }

    @Test
    void pasar_mas_que_el_ultimo_tramo_lo_reasigna_entero_y_sigue_con_el_anterior() {
        mt_TareaTramo temprano = tramo(1L, tareaA, a(9, 0), a(9, 15));
        mt_TareaTramo tarde = tramo(2L, tareaA, a(11, 0), a(12, 0));
        tramo(3L, tareaB, a(10, 0), a(10, 30));
        long antes = totalSegundos();

        servicio.redistribuir(1, 7, dia, 1L, 2L, 70, null);

        assertThat(tarde.getTarea()).isSameAs(tareaB);
        assertThat(tarde.getCierre()).isEqualTo(mt_TareaTramo.CIERRE_AJUSTE);
        assertThat(temprano.getFin()).isEqualTo(a(9, 5));
        assertThat(totalSegundos()).isEqualTo(antes);
        assertThat(segundosDe(tareaA)).isEqualTo(5 * 60);
        assertThat(segundosDe(tareaB)).isEqualTo(30 * 60 + 70 * 60);
    }

    @Test
    void sin_tiempo_ese_dia_el_destino_tiene_que_ser_propio_o_de_trabajo_continuo() {
        tramo(1L, tareaA, a(9, 0), a(10, 0));
        // la tarea C existe, pero el usuario no trabajó en ella ese día
        tramo(2L, tareaC, dia.minusDays(1).atTime(9, 0), dia.minusDays(1).atTime(10, 0));

        assertThatThrownBy(() -> servicio.redistribuir(1, 7, dia, 1L, 3L, 10, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("trabajada ese día");
        verify(ajustes, never()).save(any());

        long antes = totalSegundos();
        long antesC = segundosDe(tareaC); // el tramo de la víspera resta fuera del día
        when(tareaService.esCompartida(tareaC)).thenReturn(true);
        servicio.redistribuir(1, 7, dia, 1L, 3L, 10, null);
        tareaB.setUsuarioAsignado(ana);
        servicio.redistribuir(1, 7, dia, 1L, 2L, 20, null);

        assertThat(segundosDe(tareaC) - antesC).isEqualTo(600);
        assertThat(segundosDe(tareaB)).isEqualTo(1200);
        assertThat(totalSegundos()).isEqualTo(antes);
    }

    @Test
    void con_un_tramo_elegido_los_minutos_salen_de_el_y_no_del_mas_reciente() {
        mt_TareaTramo temprano = tramo(1L, tareaA, a(9, 0), a(9, 30).plusSeconds(40));
        mt_TareaTramo tarde = tramo(2L, tareaA, a(11, 0), a(12, 0));
        tramo(3L, tareaB, a(10, 0), a(10, 30));
        long antes = totalSegundos();

        assertThatThrownBy(() -> servicio.redistribuir(1, 7, dia, 1L, 2L, 31, null, 1L, false))
                .hasMessageContaining("Ese tramo solo tiene 30 min");
        // Pedirlo entero lo mueve completo, con sus segundos sueltos
        servicio.redistribuir(1, 7, dia, 1L, 2L, 30, null, 1L, false);

        assertThat(temprano.getTarea()).isSameAs(tareaB);
        assertThat(tarde.getTarea()).isSameAs(tareaA);
        assertThat(tarde.getFin()).isEqualTo(a(12, 0));
        assertThat(totalSegundos()).isEqualTo(antes);
        assertThatThrownBy(() -> servicio.redistribuir(1, 7, dia, 1L, 2L, 5, null, 1L, false))
                .hasMessageContaining("ya no tiene tiempo");
    }

    @Test
    void desde_el_principio_se_pasan_los_primeros_minutos_del_tramo() {
        mt_TareaTramo origen = tramo(1L, tareaA, a(9, 0), a(10, 0));
        tramo(2L, tareaB, a(10, 0), a(10, 30));
        long antes = totalSegundos();

        servicio.redistribuir(1, 7, dia, 1L, 2L, 20, null, 1L, true);

        assertThat(origen.getInicio()).isEqualTo(a(9, 20));
        assertThat(origen.getFin()).isEqualTo(a(10, 0));
        assertThat(guardados).anyMatch(t -> t.getTarea() == tareaB && t.getInicio().equals(a(9, 0)) && t.getFin().equals(a(9, 20)));
        assertThat(totalSegundos()).isEqualTo(antes);
        assertThatThrownBy(() -> servicio.redistribuir(1, 7, dia, 1L, 2L, 5, null, null, true))
                .hasMessageContaining("indicar el tramo");
    }

    @Test
    void si_el_origen_no_tiene_tiempo_suficiente_se_dice_cuanto_hay() {
        tramo(1L, tareaA, a(9, 0), a(9, 10));
        tramo(2L, tareaB, a(10, 0), a(10, 30));
        long antes = totalSegundos();

        assertThatThrownBy(() -> servicio.redistribuir(1, 7, dia, 1L, 2L, 30, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("solo tiene 10 min");
        assertThat(totalSegundos()).isEqualTo(antes);
        verify(ajustes, never()).save(any());
    }

    @Test
    void el_tramo_que_esta_corriendo_no_se_toca_ni_cuenta_como_disponible() {
        LocalDateTime inicio = a(13, 0);
        mt_TareaTramo corriendo = tramo(1L, tareaA, inicio, null);
        tramo(2L, tareaA, a(9, 0), a(9, 10));
        tramo(3L, tareaB, a(10, 0), a(10, 30));

        assertThatThrownBy(() -> servicio.redistribuir(1, 7, dia, 1L, 2L, 30, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("solo tiene 10 min");

        servicio.redistribuir(1, 7, dia, 1L, 2L, 10, null);
        assertThat(corriendo.getFin()).isNull();
        assertThat(corriendo.getTarea()).isSameAs(tareaA);
        assertThat(corriendo.getInicio()).isEqualTo(inicio);
    }

    @Test
    void los_datos_no_validos_se_rechazan() {
        assertThatThrownBy(() -> servicio.redistribuir(1, 7, dia, 1L, 1L, 10, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servicio.redistribuir(1, 7, dia, 1L, 2L, 0, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servicio.redistribuir(1, 7, dia, 1L, 2L, 1441, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servicio.redistribuir(1, 7, dia, 1L, 2L, 10, "x".repeat(251)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anadir_crea_un_tramo_anadido_y_lo_registra() {
        tramo(1L, tareaA, a(9, 0), a(10, 0));

        servicio.anadir(1, 7, 2L, a(11, 0), a(11, 45), "Reunión fuera del ordenador");

        assertThat(guardados).hasSize(2);
        mt_TareaTramo nuevo = guardados.get(1);
        assertThat(nuevo.getTarea()).isSameAs(tareaB);
        assertThat(nuevo.getCierre()).isEqualTo(mt_TareaTramo.CIERRE_ANADIDO);
        assertThat(nuevo.getInicio()).isEqualTo(a(11, 0));
        assertThat(nuevo.getFin()).isEqualTo(a(11, 45));
        ArgumentCaptor<mt_TareaAjuste> registro = ArgumentCaptor.forClass(mt_TareaAjuste.class);
        verify(ajustes).save(registro.capture());
        assertThat(registro.getValue().getTipo()).isEqualTo(mt_TareaAjuste.ANADIR);
        assertThat(registro.getValue().getSegundos()).isEqualTo(45 * 60);
    }

    @Test
    void anadir_algo_que_se_solapa_con_tiempo_registrado_se_rechaza() {
        tramo(1L, tareaA, a(9, 0), a(10, 0));

        assertThatThrownBy(() -> servicio.anadir(1, 7, 2L, a(9, 30), a(10, 30), null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("solapa");
        assertThat(guardados).hasSize(1);
        verify(ajustes, never()).save(any());
    }

    @Test
    void anadir_tiempo_en_el_futuro_o_mal_formado_se_rechaza() {
        LocalDateTime manana = LocalDateTime.now().plusDays(1);

        assertThatThrownBy(() -> servicio.anadir(1, 7, 2L, manana, manana.plusHours(1), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("futuro");
        assertThatThrownBy(() -> servicio.anadir(1, 7, 2L, a(11, 0), a(10, 0), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servicio.anadir(1, 7, 2L, a(0, 0), a(13, 0), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("12");
        assertThat(guardados).isEmpty();
    }

    @Test
    void el_tiempo_medido_no_se_puede_quitar() {
        mt_TareaTramo medido = tramo(1L, tareaA, a(9, 0), a(10, 0));
        mt_TareaTramo ajustado = tramo(2L, tareaA, a(10, 0), a(11, 0));
        ajustado.setCierre(mt_TareaTramo.CIERRE_AJUSTE);
        mt_TareaTramo corriendo = tramo(3L, tareaA, a(12, 0), null);
        when(tramos.findById(1L)).thenReturn(Optional.of(medido));
        when(tramos.findById(2L)).thenReturn(Optional.of(ajustado));
        when(tramos.findById(3L)).thenReturn(Optional.of(corriendo));

        for (long id : new long[]{1L, 2L, 3L}) {
            assertThatThrownBy(() -> servicio.quitarAnadido(1, id))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("no se borra");
        }
        verify(tramos, never()).delete(any());
    }

    @Test
    void lo_anadido_a_mano_si_se_puede_deshacer() {
        mt_TareaTramo anadido = tramo(1L, tareaA, a(11, 0), a(11, 30));
        anadido.setCierre(mt_TareaTramo.CIERRE_ANADIDO);
        when(tramos.findById(1L)).thenReturn(Optional.of(anadido));

        servicio.quitarAnadido(1, 1L);

        verify(tramos).delete(anadido);
        ArgumentCaptor<mt_TareaAjuste> registro = ArgumentCaptor.forClass(mt_TareaAjuste.class);
        verify(ajustes).save(registro.capture());
        assertThat(registro.getValue().getTipo()).isEqualTo(mt_TareaAjuste.QUITAR_ANADIDO);
        assertThat(registro.getValue().getSegundos()).isEqualTo(30 * 60);
    }
}
