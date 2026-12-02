package api.aura.service.modulo_tareas;

import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_CosteHora;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_CosteHoraRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TareaTiempoCosteServiceTest {

    private final mt_CosteHoraRepository costes = mock(mt_CosteHoraRepository.class);
    private final UsuarioRepository usuarios = mock(UsuarioRepository.class);
    private final TareaTiempoCosteService servicio = new TareaTiempoCosteService(costes, usuarios);

    private static mt_CosteHora coste(String desde, String euros) {
        return mt_CosteHora.builder().usuarioId(8).desde(LocalDate.parse(desde)).eurosHora(new BigDecimal(euros)).build();
    }

    @Test
    void el_coste_vigente_es_el_mas_reciente_que_ya_habia_empezado() {
        List<mt_CosteHora> historial = List.of(coste("2026-01-01", "15"), coste("2026-07-01", "18"), coste("2027-01-01", "20"));

        assertThat(TareaTiempoCosteService.costeVigente(historial, LocalDate.of(2026, 3, 10))).isEqualByComparingTo("15");
        assertThat(TareaTiempoCosteService.costeVigente(historial, LocalDate.of(2026, 7, 1))).isEqualByComparingTo("18");
        assertThat(TareaTiempoCosteService.costeVigente(historial, LocalDate.of(2026, 12, 31))).isEqualByComparingTo("18");
    }

    @Test
    void antes_de_su_primer_coste_no_hay_coste() {
        assertThat(TareaTiempoCosteService.costeVigente(List.of(coste("2026-01-01", "15")), LocalDate.of(2025, 12, 31))).isNull();
        assertThat(TareaTiempoCosteService.costeVigente(List.of(), LocalDate.of(2026, 1, 1))).isNull();
    }

    @Test
    void rechaza_costes_negativos_o_absurdos_y_datos_incompletos() {
        LocalDate d = LocalDate.of(2026, 1, 1);
        assertThatThrownBy(() -> servicio.guardar(1, 8, d, new BigDecimal("-1"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servicio.guardar(1, 8, d, new BigDecimal("1001"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servicio.guardar(1, 8, null, new BigDecimal("10"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servicio.guardar(1, null, d, new BigDecimal("10"))).isInstanceOf(IllegalArgumentException.class);
        verify(costes, never()).save(any());
    }

    @Test
    void un_trabajador_que_no_existe_se_rechaza() {
        when(usuarios.findById(99)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> servicio.guardar(1, 99, LocalDate.of(2026, 1, 1), new BigDecimal("10")))
                .isInstanceOf(IllegalArgumentException.class);
        verify(costes, never()).save(any());
    }

    @Test
    void guardar_para_una_fecha_que_ya_existe_la_sustituye_y_deja_al_autor() {
        LocalDate d = LocalDate.of(2026, 1, 1);
        mt_CosteHora existente = coste("2026-01-01", "15");
        existente.setId(5L);
        when(usuarios.findById(8)).thenReturn(Optional.of(new Usuario()));
        when(costes.findByUsuarioIdAndDesde(8, d)).thenReturn(Optional.of(existente));
        when(usuarios.findAll()).thenReturn(List.of());

        servicio.guardar(1, 8, d, new BigDecimal("16.555"));

        assertThat(existente.getEurosHora()).isEqualByComparingTo("16.56");
        assertThat(existente.getAutorId()).isEqualTo(1);
        verify(costes).save(existente);
    }
}
