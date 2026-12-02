package api.aura.controller;

import api.aura.config.AuraUserHolder;
import api.aura.config.UsuarioSesion;
import api.aura.controller.modulo_tareas.TareaTiempoCosteController;
import api.aura.dto.modulo_tareas.CosteHoraDTO;
import api.aura.service.modulo_tareas.TareaTiempoCosteService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** El coste por hora de los trabajadores es cosa de administradores (nivel 1). */
class TareaTiempoCostePermisosTest {

    private final TareaTiempoCosteService servicio = mock(TareaTiempoCosteService.class);
    private final TareaTiempoCosteController controlador = new TareaTiempoCosteController(servicio);

    @AfterEach
    void limpiar() {
        AuraUserHolder.clear();
    }

    private CosteHoraDTO.GuardarRequest peticion() {
        CosteHoraDTO.GuardarRequest r = new CosteHoraDTO.GuardarRequest();
        r.setUsuarioId(8);
        r.setDesde(LocalDate.of(2026, 1, 1));
        r.setEurosHora(new BigDecimal("18.50"));
        return r;
    }

    @Test
    void sin_sesion_nada_funciona() {
        assertThatThrownBy(controlador::listar).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.guardar(peticion())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.eliminar(3L)).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(servicio);
    }

    @Test
    void un_usuario_sin_nivel_1_no_ve_ni_cambia_costes() {
        AuraUserHolder.set(new UsuarioSesion(8, "Ana", 2));

        assertThatThrownBy(controlador::listar).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> controlador.guardar(peticion())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> controlador.eliminar(3L)).isInstanceOf(SecurityException.class);
        verifyNoInteractions(servicio);
    }

    @Test
    void un_administrador_guarda_con_su_identidad_como_autor() {
        AuraUserHolder.set(new UsuarioSesion(1, "Admin", 1));

        assertThatCode(controlador::listar).doesNotThrowAnyException();
        assertThatCode(() -> controlador.guardar(peticion())).doesNotThrowAnyException();
        assertThatCode(() -> controlador.eliminar(3L)).doesNotThrowAnyException();

        verify(servicio).guardar(1, 8, LocalDate.of(2026, 1, 1), new BigDecimal("18.50"));
        verify(servicio).eliminar(3L);
    }
}
