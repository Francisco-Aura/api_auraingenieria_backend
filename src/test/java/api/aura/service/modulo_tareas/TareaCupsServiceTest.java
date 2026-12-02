package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.TareaCupsDTO;
import api.aura.entity.Cliente;
import api.aura.entity.PuntoSuministro;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaCups;
import api.aura.repository.PuntoSuministroRepository;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_TareaCupsRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TareaCupsServiceTest {

    private static final String CUPS_1 = "ES0021000000000001AA";
    private static final String CUPS_2 = "ES0021000000000002BB";

    private final mt_TareaCupsRepository cups = mock(mt_TareaCupsRepository.class);
    private final mt_TareaRepository tareas = mock(mt_TareaRepository.class);
    private final UsuarioRepository usuarios = mock(UsuarioRepository.class);
    private final PuntoSuministroRepository puntos = mock(PuntoSuministroRepository.class);
    private final TareaCupsService servicio = new TareaCupsService(cups, tareas, usuarios, puntos);

    private mt_Tarea tarea;

    @BeforeEach
    void preparar() {
        tarea = new mt_Tarea();
        tarea.setId(10L);
        tarea.setTitulo("Revisión facturas · Cliente");
        tarea.setUsuarioAsignado(Usuario.builder().id(7).nombre("Ana").build());
        tarea.setClienteRelacionado(Cliente.builder().id(3).nombre("Cliente").build());
        when(tareas.findById(10L)).thenReturn(Optional.of(tarea));
        when(usuarios.getReferenceById(7)).thenReturn(Usuario.builder().id(7).nombre("Ana").build());
        PuntoSuministro p1 = new PuntoSuministro();
        p1.setCUPSluz(CUPS_1);
        p1.setDireccion("Calle 1");
        PuntoSuministro p2 = new PuntoSuministro();
        p2.setCUPSluz(CUPS_2);
        when(puntos.findByClienteId(3)).thenReturn(List.of(p1, p2));
        when(puntos.findActivosPorClienteId(3)).thenReturn(List.of(p1, p2));
        when(cups.save(any(mt_TareaCups.class))).thenAnswer(i -> {
            mt_TareaCups c = i.getArgument(0);
            c.setId(1L);
            return c;
        });
    }

    @Test
    void anota_los_cups_del_cliente_normalizados() {
        List<TareaCupsDTO.Marca> nuevas = servicio.marcar(10L, 7, false, List.of(" es0021 000000000001aa ", CUPS_2));

        assertThat(nuevas).extracting(TareaCupsDTO.Marca::cups).containsExactly(CUPS_1, CUPS_2);
        verify(cups, times(2)).save(any(mt_TareaCups.class));
    }

    @Test
    void un_cups_ya_anotado_hoy_por_la_misma_persona_no_se_repite() {
        when(cups.existsByTarea_IdAndCupsAndUsuario_IdAndFecha(10L, CUPS_1, 7, LocalDate.now())).thenReturn(true);

        List<TareaCupsDTO.Marca> nuevas = servicio.marcar(10L, 7, false, List.of(CUPS_1, CUPS_2));

        assertThat(nuevas).extracting(TareaCupsDTO.Marca::cups).containsExactly(CUPS_2);
    }

    @Test
    void un_cups_de_otro_cliente_se_rechaza() {
        assertThatThrownBy(() -> servicio.marcar(10L, 7, false, List.of("ES9999999999999999ZZ")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no es de este cliente");
        verify(cups, never()).save(any());
    }

    @Test
    void solo_quien_tiene_la_tarea_o_un_administrador_anota() {
        assertThatThrownBy(() -> servicio.marcar(10L, 8, false, List.of(CUPS_1))).isInstanceOf(SecurityException.class);

        assertThat(servicio.marcar(10L, 8, true, List.of(CUPS_1))).hasSize(1);
    }

    @Test
    void una_tarea_sin_cliente_admite_cualquier_cups() {
        tarea.setClienteRelacionado(null);

        assertThat(servicio.marcar(10L, 7, false, List.of("ES9999999999999999ZZ"))).hasSize(1);
    }

    @Test
    void sin_cups_avisa() {
        assertThatThrownBy(() -> servicio.marcar(10L, 7, false, List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void los_disponibles_son_los_del_cliente_y_marcan_los_de_hoy() {
        mt_TareaCups hoy = mt_TareaCups.builder().id(1L).tarea(tarea).cups(CUPS_1).usuario(Usuario.builder().id(7).nombre("Ana").build())
                .fecha(LocalDate.now()).build();
        when(cups.deLaTarea(10L)).thenReturn(List.of(hoy));

        List<TareaCupsDTO.Disponible> lista = servicio.disponibles(10L, 7);

        assertThat(lista).extracting(TareaCupsDTO.Disponible::cups).containsExactly(CUPS_1, CUPS_2);
        assertThat(lista).extracting(TareaCupsDTO.Disponible::marcadoHoy).containsExactly(true, false);
    }

    @Test
    void quitar_una_anotacion_ajena_se_rechaza() {
        mt_TareaCups ajena = mt_TareaCups.builder().id(5L).tarea(tarea).cups(CUPS_1).usuario(Usuario.builder().id(9).build())
                .fecha(LocalDate.now()).build();
        when(cups.findById(5L)).thenReturn(Optional.of(ajena));

        assertThatThrownBy(() -> servicio.quitar(10L, 5L, 7, false)).isInstanceOf(SecurityException.class);
        servicio.quitar(10L, 5L, 7, true);
        verify(cups).delete(ajena);
    }
}
