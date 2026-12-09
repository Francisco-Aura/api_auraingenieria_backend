package api.aura.controller;

import api.aura.config.AuraUserHolder;
import api.aura.config.UsuarioSesion;
import api.aura.controller.modulo_tareas.TareaTiempoAjusteController;
import api.aura.dto.modulo_tareas.TiempoAjusteDTO;
import api.aura.service.modulo_tareas.TareaTiempoAjusteService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** Ajustar el tiempo de un usuario es cosa de administradores (nivel 1), también el suyo propio; verlo, de su dueño. */
class TareaTiempoAjustePermisosTest {

    private final TareaTiempoAjusteService servicio = mock(TareaTiempoAjusteService.class);
    private final TareaTiempoAjusteController controlador = new TareaTiempoAjusteController(servicio);
    private final LocalDate hoy = LocalDate.now();

    @AfterEach
    void limpiar() {
        AuraUserHolder.clear();
    }

    private TiempoAjusteDTO.RedistribuirRequest redistribuir() {
        TiempoAjusteDTO.RedistribuirRequest r = new TiempoAjusteDTO.RedistribuirRequest();
        r.setUsuarioId(8);
        r.setFecha(hoy);
        r.setOrigenTareaId(1L);
        r.setDestinoTareaId(2L);
        r.setMinutos(20);
        return r;
    }

    private TiempoAjusteDTO.AnadirRequest anadir() {
        TiempoAjusteDTO.AnadirRequest r = new TiempoAjusteDTO.AnadirRequest();
        r.setUsuarioId(8);
        r.setTareaId(1L);
        return r;
    }

    @Test
    void sin_sesion_nada_funciona() {
        assertThatThrownBy(() -> controlador.dia(8, hoy)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.redistribuir(redistribuir())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.anadir(anadir())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.quitarAnadido(5L)).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(servicio);
    }

    @Test
    void un_usuario_sin_nivel_1_no_puede_ajustar_nada_ni_lo_suyo() {
        AuraUserHolder.set(new UsuarioSesion(8, "Ana", 2));

        assertThatThrownBy(() -> controlador.dia(9, hoy)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> controlador.redistribuir(redistribuir())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> controlador.anadir(anadir())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> controlador.quitarAnadido(5L)).isInstanceOf(SecurityException.class);
        verifyNoInteractions(servicio);
    }

    @Test
    void un_usuario_ve_su_propio_dia() {
        AuraUserHolder.set(new UsuarioSesion(8, "Ana", 2));

        controlador.dia(8, hoy);

        verify(servicio).dia(8, hoy);
    }

    @Test
    void un_administrador_ajusta_con_su_identidad_como_autor() {
        AuraUserHolder.set(new UsuarioSesion(1, "Admin", 1));

        assertThatCode(() -> controlador.dia(8, hoy)).doesNotThrowAnyException();
        assertThatCode(() -> controlador.redistribuir(redistribuir())).doesNotThrowAnyException();
        assertThatCode(() -> controlador.anadir(anadir())).doesNotThrowAnyException();
        assertThatCode(() -> controlador.quitarAnadido(5L)).doesNotThrowAnyException();

        verify(servicio).dia(8, hoy);
        verify(servicio).redistribuir(1, 8, hoy, 1L, 2L, 20, null, null, false);
        verify(servicio).quitarAnadido(1, 5L);
    }
}
