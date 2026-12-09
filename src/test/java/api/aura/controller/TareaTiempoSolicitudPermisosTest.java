package api.aura.controller;

import api.aura.config.AuraUserHolder;
import api.aura.config.UsuarioSesion;
import api.aura.controller.modulo_tareas.TareaTiempoSolicitudController;
import api.aura.dto.modulo_tareas.TiempoSolicitudDTO;
import api.aura.service.modulo_tareas.TareaTiempoSolicitudService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** Cada usuario pide y ve lo suyo; resolver las solicitudes es cosa de administradores (nivel 1). */
class TareaTiempoSolicitudPermisosTest {

    private final TareaTiempoSolicitudService servicio = mock(TareaTiempoSolicitudService.class);
    private final TareaTiempoSolicitudController controlador = new TareaTiempoSolicitudController(servicio);
    private final LocalDate hoy = LocalDate.now();

    @AfterEach
    void limpiar() {
        AuraUserHolder.clear();
    }

    @Test
    void sin_sesion_nada_funciona() {
        assertThatThrownBy(() -> controlador.delDia(8, hoy)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(controlador::pendientes).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.crear(new TiempoSolicitudDTO.NuevaRequest())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.aprobar(5L)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.rechazar(5L, null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.retirar(5L)).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(servicio);
    }

    @Test
    void un_usuario_sin_nivel_1_no_resuelve_ni_ve_lo_de_otros() {
        AuraUserHolder.set(new UsuarioSesion(8, "Ana", 2));

        assertThatThrownBy(() -> controlador.aprobar(5L)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> controlador.rechazar(5L, null)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> controlador.delDia(9, hoy)).isInstanceOf(SecurityException.class);
        verifyNoInteractions(servicio);
    }

    @Test
    void un_usuario_pide_retira_y_ve_como_si_mismo() {
        AuraUserHolder.set(new UsuarioSesion(8, "Ana", 2));
        TiempoSolicitudDTO.NuevaRequest r = new TiempoSolicitudDTO.NuevaRequest();

        controlador.delDia(8, hoy);
        controlador.pendientes();
        controlador.crear(r);
        controlador.retirar(5L);

        verify(servicio).delDia(8, hoy);
        verify(servicio).pendientes(8);
        verify(servicio).crear(8, r);
        verify(servicio).retirar(8, 5L);
    }

    @Test
    void un_administrador_ve_las_de_todos_y_resuelve_con_su_identidad() {
        AuraUserHolder.set(new UsuarioSesion(1, "Admin", 1));

        controlador.pendientes();
        controlador.aprobar(5L);
        controlador.rechazar(6L, null);

        verify(servicio).pendientes(null);
        verify(servicio).aprobar(1, 5L);
        verify(servicio).rechazar(1, 6L, null);
    }
}
