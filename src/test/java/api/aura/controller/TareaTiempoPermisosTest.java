package api.aura.controller;

import api.aura.config.AuraUserHolder;
import api.aura.config.UsuarioSesion;
import api.aura.controller.modulo_tareas.TareaTiempoController;
import api.aura.service.modulo_tareas.TareaTiempoService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** El tiempo se controla siempre con la identidad de la sesión; el resumen de otro usuario es cosa de administradores. */
class TareaTiempoPermisosTest {

    private final TareaTiempoService servicio = mock(TareaTiempoService.class);
    private final api.aura.service.modulo_tareas.TareaTiempoPresupuestoService presupuesto = mock(api.aura.service.modulo_tareas.TareaTiempoPresupuestoService.class);
    private final api.aura.service.modulo_tareas.TareaService tareas = mock(api.aura.service.modulo_tareas.TareaService.class);
    private final TareaTiempoController controlador = new TareaTiempoController(servicio, tareas, mock(api.aura.service.modulo_tareas.TareaTiempoAnalisisService.class), presupuesto,
            mock(api.aura.service.modulo_tareas.TareaActividadService.class), mock(api.aura.service.modulo_tareas.TareaLlamadaService.class),
            mock(api.aura.service.modulo_tareas.TareaRepartoClientesService.class));
    private final LocalDate hoy = LocalDate.now();

    @AfterEach
    void limpiar() {
        AuraUserHolder.clear();
    }

    @Test
    void sin_sesion_nada_funciona() {
        assertThatThrownBy(() -> controlador.iniciar(1L, null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.pausar(0, null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(controlador::reanudar).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(controlador::volver).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(controlador::actividades).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.iniciarLlamada(null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.colgarLlamada(null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.registrarLlamada(java.time.Instant.now().minusSeconds(60), java.time.Instant.now(), null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.clienteDeLaLlamada(3)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.tareaDeLlamada(null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.tareaDeActividad(1L, 2L, null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(controlador::activo).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.porMeses(1L)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controlador.resumen(null, false, hoy, hoy)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void el_desglose_de_actividades_internas_por_persona_es_solo_de_administradores() {
        assertThatThrownBy(() -> controlador.internas(hoy)).isInstanceOf(ResponseStatusException.class);
        AuraUserHolder.set(new UsuarioSesion(7, "Ana", 2));
        assertThatThrownBy(() -> controlador.internas(hoy)).isInstanceOf(SecurityException.class);
        AuraUserHolder.set(new UsuarioSesion(1, "Fran", 1));
        assertThatCode(() -> controlador.internas(hoy)).doesNotThrowAnyException();
        verify(servicio).internasPorMes(java.time.YearMonth.from(hoy), 6);
    }

    @Test
    void el_tiempo_por_cliente_es_solo_de_administradores() {
        assertThatThrownBy(() -> controlador.clientes(hoy)).isInstanceOf(ResponseStatusException.class);
        AuraUserHolder.set(new UsuarioSesion(7, "Ana", 2));
        assertThatThrownBy(() -> controlador.clientes(hoy)).isInstanceOf(SecurityException.class);
        AuraUserHolder.set(new UsuarioSesion(1, "Fran", 1));
        assertThatCode(() -> controlador.clientes(hoy)).doesNotThrowAnyException();
        verify(servicio).clientesPorMes(java.time.YearMonth.from(hoy), 6);
    }

    @Test
    void las_acciones_usan_el_usuario_de_la_sesion() {
        AuraUserHolder.set(new UsuarioSesion(7, "Ana", 2));

        controlador.iniciar(10L, null);
        controlador.pausar(0, null);

        verify(servicio).iniciar(10L, 7, null);
        verify(servicio).pausar(7, 0, null);
    }

    @Test
    void un_usuario_ve_su_resumen_pero_no_el_de_otro() {
        AuraUserHolder.set(new UsuarioSesion(7, "Ana", 2));

        assertThatCode(() -> controlador.resumen(null, false, hoy, hoy)).doesNotThrowAnyException();
        assertThatCode(() -> controlador.resumen(7, false, hoy, hoy)).doesNotThrowAnyException();
        assertThatThrownBy(() -> controlador.resumen(8, false, hoy, hoy)).isInstanceOf(SecurityException.class);
    }

    @Test
    void el_tiempo_por_meses_lo_ve_quien_ve_la_tarea() {
        AuraUserHolder.set(new UsuarioSesion(7, "Ana", 2));
        org.mockito.Mockito.when(tareas.puedeVerTarea(10L, 7)).thenReturn(true);

        assertThatCode(() -> controlador.porMeses(10L)).doesNotThrowAnyException();
        assertThatThrownBy(() -> controlador.porMeses(11L)).isInstanceOf(SecurityException.class);
        verify(servicio).porMeses(10L);
        org.mockito.Mockito.verifyNoMoreInteractions(servicio);
    }

    @Test
    void cada_trabajador_ve_solo_su_jornada_y_los_administradores_todo() {
        var suya = mock(api.aura.dto.modulo_tareas.PresupuestoTiempoDTO.Trabajador.class);
        var ajena = mock(api.aura.dto.modulo_tareas.PresupuestoTiempoDTO.Trabajador.class);
        org.mockito.Mockito.when(suya.getUsuarioId()).thenReturn(7);
        org.mockito.Mockito.when(ajena.getUsuarioId()).thenReturn(8);
        var completo = new api.aura.dto.modulo_tareas.PresupuestoTiempoDTO.Presupuesto(2026, hoy, 1700, 1500, 14,
                java.util.List.of(mock(api.aura.dto.modulo_tareas.PresupuestoTiempoDTO.ClienteGrupo.class)), java.util.List.of(suya, ajena));
        org.mockito.Mockito.when(presupuesto.calcular(2026)).thenReturn(completo);

        AuraUserHolder.set(new UsuarioSesion(7, "Ana", 2));
        var visto = controlador.presupuesto(2026);
        assertThat(visto.getClientes()).isEmpty();
        assertThat(visto.getTrabajadores()).containsExactly(suya);

        AuraUserHolder.set(new UsuarioSesion(1, "Admin", 1));
        assertThat(controlador.presupuesto(2026)).isSameAs(completo);
    }

    @Test
    void un_administrador_ve_el_resumen_de_cualquiera() {
        AuraUserHolder.set(new UsuarioSesion(1, "Admin", 1));

        assertThatCode(() -> controlador.resumen(8, false, hoy, hoy)).doesNotThrowAnyException();
        verify(servicio).resumen(8, hoy, hoy);
    }

    @Test
    void el_resumen_de_todos_es_solo_de_administradores() {
        AuraUserHolder.set(new UsuarioSesion(7, "Ana", 2));
        assertThatThrownBy(() -> controlador.resumen(null, true, hoy, hoy)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> controlador.analisis(null, true, hoy, hoy)).isInstanceOf(SecurityException.class);

        AuraUserHolder.set(new UsuarioSesion(1, "Admin", 1));
        assertThatCode(() -> controlador.resumen(null, true, hoy, hoy)).doesNotThrowAnyException();
        verify(servicio).resumen(null, hoy, hoy);
    }
}
