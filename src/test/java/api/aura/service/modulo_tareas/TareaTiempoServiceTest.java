package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.TiempoDTO;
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

import java.time.LocalDate;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TareaTiempoServiceTest {

    private final mt_TareaTramoRepository tramos = mock(mt_TareaTramoRepository.class);
    private final mt_TareaRepository tareas = mock(mt_TareaRepository.class);
    private final mt_TareaEstadoRepository estados = mock(mt_TareaEstadoRepository.class);
    private final UsuarioRepository usuarios = mock(UsuarioRepository.class);
    private final TareaService tareaService = mock(TareaService.class);
    private final TareaTiempoService servicio = new TareaTiempoService(tramos, tareas, estados, usuarios, tareaService);

    private final mt_TareaEstado enCurso = estado(2L, true, false);
    private final mt_TareaEstado pendiente = estado(1L, false, false);
    private final mt_TareaEstado completado = estado(3L, false, true);

    @BeforeEach
    void preparar() {
        when(usuarios.getReferenceById(7)).thenReturn(Usuario.builder().id(7).build());
        when(estados.findByCuentaTiempoTrueAndEstadoFinalFalseOrderByOrdenAsc()).thenReturn(List.of(enCurso));
        when(tramos.ultimosCerrados(any(), any())).thenReturn(List.of());
        when(tramos.solapados(any(), any(), any())).thenReturn(List.of());
    }

    private static mt_TareaEstado estado(Long id, boolean cuentaTiempo, boolean fin) {
        return mt_TareaEstado.builder().id(id).nombre("e" + id).estadoFinal(fin).cuentaTiempo(cuentaTiempo)
                .esBloqueo(false).orden(id.intValue()).build();
    }

    private mt_Tarea tarea(Long id, Integer asignado, mt_TareaEstado estado) {
        mt_Tarea t = new mt_Tarea();
        t.setId(id);
        t.setTitulo("Tarea " + id);
        t.setEstado(estado);
        if (asignado != null) {
            t.setUsuarioAsignado(Usuario.builder().id(asignado).build());
        }
        when(tareas.findById(id)).thenReturn(Optional.of(t));
        return t;
    }

    private mt_TareaTramo abierto(mt_Tarea tarea, LocalDateTime inicio) {
        return mt_TareaTramo.builder().id(50L).tarea(tarea).inicio(inicio).build();
    }

    @Test
    void un_tramo_que_cruza_el_cambio_de_mes_reparte_su_tiempo() {
        mt_Tarea t = tarea(10L, 7, enCurso);
        LocalDateTime cambio = LocalDateTime.of(2026, 11, 1, 0, 0);
        mt_TareaTramo aCaballo = abierto(t, cambio.minusHours(1));
        aCaballo.setFin(cambio.plusHours(2));
        mt_TareaTramo deOctubre = abierto(t, cambio.minusDays(10));
        deOctubre.setFin(cambio.minusDays(10).plusMinutes(30));
        when(tramos.deLaTarea(10L)).thenReturn(List.of(deOctubre, aCaballo));

        assertThat(servicio.porMeses(10L))
                .extracting(m -> m.getMes() + "=" + m.getSegundos())
                .containsExactly("2026-11=7200", "2026-10=5400");
        assertThat(TareaTiempoService.segundosDelMes(List.of(deOctubre, aCaballo), cambio.plusDays(4))).isEqualTo(7200);
        assertThat(TareaTiempoService.segundosDelMes(List.of(deOctubre, aCaballo), cambio.plusMonths(1))).isZero();
        assertThat(TareaTiempoService.segundosTotales(List.of(deOctubre, aCaballo), cambio.plusDays(4))).isEqualTo(12600);
    }

    @Test
    void las_actividades_internas_se_desglosan_por_persona_y_mes() {
        mt_Tarea reuniones = tarea(20L, null, enCurso);
        reuniones.setSubcategoria(api.aura.entity.modulo_tareas.mt_SubCategoria.builder().nombre("Reuniones").build());
        mt_Tarea deCliente = tarea(21L, 7, enCurso);
        when(tareaService.esActividadInterna(reuniones)).thenReturn(true);
        LocalDateTime cambio = LocalDateTime.of(2026, 11, 1, 0, 0);
        mt_TareaTramo aCaballo = abierto(reuniones, cambio.minusHours(1));
        aCaballo.setUsuario(Usuario.builder().id(7).nombre("Ana").build());
        aCaballo.setFin(cambio.plusHours(2));
        mt_TareaTramo otro = abierto(reuniones, cambio.plusDays(3));
        otro.setUsuario(Usuario.builder().id(8).nombre("Luis").build());
        otro.setFin(cambio.plusDays(3).plusMinutes(30));
        mt_TareaTramo ajeno = abierto(deCliente, cambio.plusDays(1));
        ajeno.setUsuario(Usuario.builder().id(7).nombre("Ana").build());
        ajeno.setFin(cambio.plusDays(1).plusHours(1));
        when(tramos.solapadosDeTodos(any(), any())).thenReturn(List.of(aCaballo, otro, ajeno));

        assertThat(servicio.internasPorMes(java.time.YearMonth.of(2026, 11), 2))
                .extracting(f -> f.getActividad() + " " + f.getPersona() + " " + f.getMes() + "=" + f.getSegundos())
                .containsExactlyInAnyOrder("Reuniones Ana 2026-10=3600", "Reuniones Ana 2026-11=7200", "Reuniones Luis 2026-11=1800");
    }

    @Test
    void el_tiempo_por_cliente_se_desglosa_por_tipo_persona_y_mes() {
        mt_Tarea deCliente = tarea(30L, null, enCurso);
        deCliente.setClienteRelacionado(api.aura.entity.Cliente.builder().id(3).nombre("Acme").build());
        deCliente.setSubcategoria(api.aura.entity.modulo_tareas.mt_SubCategoria.builder().nombre("Incidencias").build());
        mt_Tarea potencial = tarea(31L, 7, enCurso);
        potencial.setClientePotencialNombre("Futuro");
        mt_Tarea interna = tarea(32L, null, enCurso);
        LocalDateTime cambio = LocalDateTime.of(2026, 11, 1, 0, 0);
        Usuario ana = Usuario.builder().id(7).nombre("Ana").build();
        List<mt_TareaTramo> lista = new java.util.ArrayList<>();
        for (mt_Tarea t : List.of(deCliente, deCliente, potencial, interna)) {
            mt_TareaTramo tramo = abierto(t, cambio.plusDays(lista.size() + 1));
            tramo.setUsuario(ana);
            tramo.setFin(tramo.getInicio().plusMinutes(10));
            lista.add(tramo);
        }
        when(tramos.solapadosDeTodos(any(), any())).thenReturn(lista);

        assertThat(servicio.clientesPorMes(java.time.YearMonth.of(2026, 11), 6))
                .extracting(f -> f.getCliente() + " " + f.getClienteId() + " " + f.getTipo() + " " + f.getPersona() + " " + f.getSegundos())
                .containsExactlyInAnyOrder("Acme 3 Incidencias Ana 1200", "Futuro null Sin subcategoría Ana 600");
    }

    @Test
    void empezar_una_tarea_ajena_se_rechaza() {
        tarea(10L, 8, enCurso);

        assertThatThrownBy(() -> servicio.iniciar(10L, 7)).isInstanceOf(SecurityException.class);
        verify(tramos, never()).save(any());
    }

    @Test
    void una_tarea_completada_no_se_puede_empezar() {
        tarea(10L, 7, completado);

        assertThatThrownBy(() -> servicio.iniciar(10L, 7)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void empezar_una_tarea_pendiente_la_pone_en_curso_y_abre_un_tramo() {
        tarea(10L, 7, pendiente);
        when(tramos.buscarAbiertoBloqueando(7)).thenReturn(Optional.empty());
        when(tramos.buscarAbierto(7)).thenReturn(Optional.empty());

        servicio.iniciar(10L, 7);

        verify(tareaService).cambiarEstado(eq(10L), any());
        verify(tramos).save(any(mt_TareaTramo.class));
    }

    @Test
    void empezar_otra_tarea_cierra_la_que_corria() {
        mt_Tarea anterior = tarea(9L, 7, enCurso);
        tarea(10L, 7, enCurso);
        mt_TareaTramo corriendo = abierto(anterior, LocalDateTime.now().minusMinutes(30));
        when(tramos.buscarAbiertoBloqueando(7)).thenReturn(Optional.of(corriendo));
        when(tramos.buscarAbierto(7)).thenReturn(Optional.empty());

        servicio.iniciar(10L, 7);

        assertThat(corriendo.getFin()).isNotNull();
        assertThat(corriendo.getCierre()).isEqualTo(mt_TareaTramo.CIERRE_CAMBIO_TAREA);
        verify(tareaService, never()).cambiarEstado(any(), any());
        // Un guardado para cerrar el tramo anterior y otro para abrir el nuevo
        verify(tramos, times(2)).save(any(mt_TareaTramo.class));
    }

    @Test
    void empezar_la_tarea_que_ya_corre_no_abre_otro_tramo() {
        mt_Tarea t = tarea(10L, 7, enCurso);
        mt_TareaTramo corriendo = abierto(t, LocalDateTime.now().minusMinutes(5));
        when(tramos.buscarAbiertoBloqueando(7)).thenReturn(Optional.of(corriendo));
        when(tramos.buscarAbierto(7)).thenReturn(Optional.of(corriendo));

        TiempoDTO.Estado e = servicio.iniciar(10L, 7);

        assertThat(e.isActivo()).isTrue();
        assertThat(corriendo.getFin()).isNull();
        verify(tramos, never()).save(any());
    }

    @Test
    void pausar_cierra_el_tramo() {
        mt_Tarea t = tarea(10L, 7, enCurso);
        mt_TareaTramo corriendo = abierto(t, LocalDateTime.now().minusMinutes(5));
        when(tramos.buscarAbiertoBloqueando(7)).thenReturn(Optional.of(corriendo));
        when(tramos.buscarAbierto(7)).thenReturn(Optional.empty());

        TiempoDTO.Estado e = servicio.pausar(7);

        assertThat(e.isActivo()).isFalse();
        assertThat(corriendo.getCierre()).isEqualTo(mt_TareaTramo.CIERRE_MANUAL);
    }

    @Test
    void pausar_con_instante_cierra_el_tramo_en_ese_momento() {
        mt_Tarea t = tarea(10L, 7, enCurso);
        LocalDateTime inicio = LocalDateTime.now().minusMinutes(60);
        mt_TareaTramo corriendo = abierto(t, inicio);
        when(tramos.buscarAbiertoBloqueando(7)).thenReturn(Optional.of(corriendo));
        when(tramos.buscarAbierto(7)).thenReturn(Optional.empty());
        java.time.Instant hace20 = java.time.Instant.now().minusSeconds(20 * 60);

        servicio.pausar(7, 0, hace20);

        assertThat(corriendo.getFin()).isBetween(LocalDateTime.now().minusMinutes(21), LocalDateTime.now().minusMinutes(19));
        assertThat(corriendo.getCierre()).isEqualTo(mt_TareaTramo.CIERRE_MANUAL);
    }

    @Test
    void pausar_con_un_instante_futuro_o_anterior_al_inicio_se_ajusta() {
        mt_Tarea t = tarea(10L, 7, enCurso);
        LocalDateTime inicio = LocalDateTime.now().minusMinutes(10);
        mt_TareaTramo corriendo = abierto(t, inicio);
        when(tramos.buscarAbiertoBloqueando(7)).thenReturn(Optional.of(corriendo));
        when(tramos.buscarAbierto(7)).thenReturn(Optional.empty());

        servicio.pausar(7, 0, java.time.Instant.now().minusSeconds(3 * 3600));

        assertThat(corriendo.getFin()).isEqualTo(inicio);
    }

    @Test
    void empezar_con_instante_abre_el_tramo_en_ese_momento() {
        tarea(10L, 7, enCurso);
        when(tramos.buscarAbiertoBloqueando(7)).thenReturn(Optional.empty());
        when(tramos.buscarAbierto(7)).thenReturn(Optional.empty());
        java.time.Instant hace15 = java.time.Instant.now().minusSeconds(15 * 60);

        servicio.iniciar(10L, 7, hace15);

        org.mockito.ArgumentCaptor<mt_TareaTramo> c = org.mockito.ArgumentCaptor.forClass(mt_TareaTramo.class);
        verify(tramos).save(c.capture());
        assertThat(c.getValue().getInicio()).isBetween(LocalDateTime.now().minusMinutes(16), LocalDateTime.now().minusMinutes(14));
    }

    @Test
    void pausar_por_inactividad_termina_el_tramo_cuando_dejo_de_haber_actividad() {
        mt_Tarea t = tarea(10L, 7, enCurso);
        LocalDateTime inicio = LocalDateTime.now().minusMinutes(30);
        mt_TareaTramo corriendo = abierto(t, inicio);
        when(tramos.buscarAbiertoBloqueando(7)).thenReturn(Optional.of(corriendo));
        when(tramos.buscarAbierto(7)).thenReturn(Optional.empty());

        servicio.pausar(7, 600);

        assertThat(corriendo.getCierre()).isEqualTo(mt_TareaTramo.CIERRE_INACTIVIDAD);
        assertThat(Duration.between(inicio, corriendo.getFin()).toMinutes()).isBetween(19L, 20L);
    }

    @Test
    void pausar_por_inactividad_nunca_deja_el_fin_antes_del_inicio() {
        mt_Tarea t = tarea(10L, 7, enCurso);
        LocalDateTime inicio = LocalDateTime.now().minusMinutes(2);
        mt_TareaTramo corriendo = abierto(t, inicio);
        when(tramos.buscarAbiertoBloqueando(7)).thenReturn(Optional.of(corriendo));
        when(tramos.buscarAbierto(7)).thenReturn(Optional.empty());

        servicio.pausar(7, 3600);

        assertThat(corriendo.getFin()).isEqualTo(inicio);
    }

    private mt_TareaTramo cerradoPorInactividad(mt_Tarea t, LocalDateTime inicio, LocalDateTime fin) {
        mt_TareaTramo tr = abierto(t, inicio);
        tr.setFin(fin);
        tr.setCierre(mt_TareaTramo.CIERRE_INACTIVIDAD);
        when(tramos.buscarAbiertoBloqueando(7)).thenReturn(Optional.empty());
        when(tramos.buscarAbierto(7)).thenReturn(Optional.empty());
        when(tramos.ultimosCerrados(org.mockito.ArgumentMatchers.eq(7), org.mockito.ArgumentMatchers.any()))
                .thenReturn(java.util.List.of(tr));
        return tr;
    }

    @Test
    void resolver_inactividad_trabajando_suma_el_tiempo_hasta_ahora() {
        LocalDateTime inicio = LocalDateTime.now().minusMinutes(40);
        mt_TareaTramo tr = cerradoPorInactividad(tarea(10L, 7, enCurso), inicio, inicio.plusMinutes(20));

        servicio.resolverInactividad(7, "TRABAJANDO", null, null);

        assertThat(Duration.between(inicio, tr.getFin()).toMinutes()).isBetween(39L, 40L);
        assertThat(tr.getCierre()).isEqualTo(mt_TareaTramo.CIERRE_INACT_TRABAJO);
    }

    @Test
    void resolver_inactividad_llamada_pasa_el_tiempo_a_otra_tarea_existente() {
        LocalDateTime inicio = LocalDateTime.now().minusMinutes(40);
        LocalDateTime fin = inicio.plusMinutes(20);
        mt_TareaTramo tr = cerradoPorInactividad(tarea(10L, 7, enCurso), inicio, fin);
        mt_Tarea destino = tarea(11L, 7, enCurso);

        servicio.resolverInactividad(7, "LLAMADA", 11L, null);

        assertThat(tr.getFin()).isEqualTo(fin);
        assertThat(tr.getCierre()).isEqualTo(mt_TareaTramo.CIERRE_INACT_LLAMADA);
        org.mockito.ArgumentCaptor<mt_TareaTramo> nuevo = org.mockito.ArgumentCaptor.forClass(mt_TareaTramo.class);
        verify(tramos).save(nuevo.capture());
        assertThat(nuevo.getValue().getTarea()).isSameAs(destino);
        assertThat(nuevo.getValue().getInicio()).isEqualTo(fin);
        assertThat(Duration.between(fin, nuevo.getValue().getFin()).toMinutes()).isBetween(19L, 20L);
    }

    @Test
    void resolver_inactividad_llamada_puede_crear_una_tarea_nueva() {
        LocalDateTime inicio = LocalDateTime.now().minusMinutes(40);
        cerradoPorInactividad(tarea(10L, 7, enCurso), inicio, inicio.plusMinutes(20));
        mt_Tarea nueva = tarea(12L, 7, enCurso);
        api.aura.dto.modulo_tareas.TareaDTO creada = new api.aura.dto.modulo_tareas.TareaDTO();
        creada.setId(12L);
        when(tareaService.crear(any())).thenReturn(creada);

        servicio.resolverInactividad(7, "LLAMADA", null, "  Llamada con cliente ");

        org.mockito.ArgumentCaptor<api.aura.dto.modulo_tareas.TareaDTO> dto =
                org.mockito.ArgumentCaptor.forClass(api.aura.dto.modulo_tareas.TareaDTO.class);
        verify(tareaService).crear(dto.capture());
        assertThat(dto.getValue().getTitulo()).isEqualTo("Llamada con cliente");
        assertThat(dto.getValue().getUsuarioAsignadoId()).isEqualTo(7);
        org.mockito.ArgumentCaptor<mt_TareaTramo> tramo = org.mockito.ArgumentCaptor.forClass(mt_TareaTramo.class);
        verify(tramos).save(tramo.capture());
        assertThat(tramo.getValue().getTarea()).isSameAs(nueva);
    }

    @Test
    void resolver_inactividad_llamada_exige_tarea_y_solo_las_propias() {
        LocalDateTime inicio = LocalDateTime.now().minusMinutes(40);
        cerradoPorInactividad(tarea(10L, 7, enCurso), inicio, inicio.plusMinutes(20));
        tarea(13L, 8, enCurso);

        assertThatThrownBy(() -> servicio.resolverInactividad(7, "LLAMADA", null, " "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servicio.resolverInactividad(7, "LLAMADA", 13L, null))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    void resolver_inactividad_bano_no_suma_el_tiempo() {
        LocalDateTime inicio = LocalDateTime.now().minusMinutes(40);
        LocalDateTime fin = inicio.plusMinutes(20);
        mt_TareaTramo tr = cerradoPorInactividad(tarea(10L, 7, enCurso), inicio, fin);

        servicio.resolverInactividad(7, "bano", null, null);

        assertThat(tr.getFin()).isEqualTo(fin);
        assertThat(tr.getCierre()).isEqualTo(mt_TareaTramo.CIERRE_INACT_BANO);
    }

    @Test
    void resolver_inactividad_sin_inactividad_pendiente_falla() {
        mt_TareaTramo tr = abierto(tarea(10L, 7, enCurso), LocalDateTime.now().minusHours(2));
        tr.setFin(LocalDateTime.now().minusHours(1));
        tr.setCierre(mt_TareaTramo.CIERRE_MANUAL);
        when(tramos.buscarAbiertoBloqueando(7)).thenReturn(Optional.empty());
        when(tramos.ultimosCerrados(org.mockito.ArgumentMatchers.eq(7), org.mockito.ArgumentMatchers.any()))
                .thenReturn(java.util.List.of(tr));

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> servicio.resolverInactividad(7, "TRABAJANDO", null, null));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> servicio.resolverInactividad(7, "otro", null, null));
    }

    @Test
    void un_tramo_olvidado_mas_de_doce_horas_se_cierra_en_el_limite() {
        mt_Tarea t = tarea(10L, 7, enCurso);
        LocalDateTime inicio = LocalDateTime.now().minusHours(30);
        mt_TareaTramo olvidado = abierto(t, inicio);
        when(tramos.buscarAbierto(7)).thenReturn(Optional.of(olvidado));

        TiempoDTO.Estado e = servicio.estadoActual(7);

        assertThat(e.isActivo()).isFalse();
        assertThat(olvidado.getFin()).isEqualTo(inicio.plusHours(12));
        assertThat(olvidado.getCierre()).isEqualTo(mt_TareaTramo.CIERRE_CADUCADO);
    }

    @Test
    void un_tramo_de_una_tarea_completada_se_cierra_cuando_se_completo() {
        mt_Tarea t = tarea(10L, 7, completado);
        LocalDateTime inicio = LocalDateTime.now().minusHours(3);
        t.setFechaFinalizacion(inicio.plusHours(1));
        mt_TareaTramo corriendo = abierto(t, inicio);
        when(tramos.buscarAbierto(7)).thenReturn(Optional.of(corriendo));

        servicio.estadoActual(7);

        assertThat(corriendo.getFin()).isEqualTo(inicio.plusHours(1));
        assertThat(corriendo.getCierre()).isEqualTo(mt_TareaTramo.CIERRE_COMPLETADA);
    }

    @Test
    void reanudar_sin_tarea_anterior_avisa() {
        when(tramos.buscarAbierto(7)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> servicio.reanudar(7)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void reanudar_vuelve_a_la_ultima_tarea() {
        mt_Tarea t = tarea(10L, 7, enCurso);
        mt_TareaTramo cerrado = abierto(t, LocalDateTime.now().minusHours(2));
        cerrado.setFin(LocalDateTime.now().minusHours(1));
        when(tramos.ultimosCerrados(any(), any())).thenReturn(List.of(cerrado));
        when(tramos.buscarAbierto(7)).thenReturn(Optional.empty());
        when(tramos.buscarAbiertoBloqueando(7)).thenReturn(Optional.empty());

        servicio.reanudar(7);

        verify(tramos).save(any(mt_TareaTramo.class));
    }

    @Test
    void el_resumen_reparte_por_dias_un_tramo_que_cruza_la_medianoche() {
        mt_Tarea a = tarea(10L, 7, enCurso);
        LocalDate d1 = LocalDate.now().minusDays(3);
        LocalDateTime medianoche = d1.plusDays(1).atStartOfDay();
        mt_TareaTramo t = abierto(a, medianoche.minusHours(1));
        t.setFin(medianoche.plusHours(2));
        when(tramos.solapados(eq(7), any(), any())).thenReturn(List.of(t));

        TiempoDTO.Resumen r = servicio.resumen(7, d1, d1.plusDays(2));

        assertThat(r.getSegundosTotales()).isEqualTo(3 * 3600);
        assertThat(r.getDias()).hasSize(2);
        assertThat(r.getDias().get(0).getFecha()).isEqualTo(d1);
        assertThat(r.getDias().get(0).getSegundos()).isEqualTo(3600);
        assertThat(r.getDias().get(1).getSegundos()).isEqualTo(2 * 3600);
    }

    @Test
    void el_resumen_suma_por_tarea_y_recorta_al_rango() {
        mt_Tarea a = tarea(10L, 7, enCurso);
        mt_Tarea b = tarea(11L, 7, enCurso);
        LocalDate dia = LocalDate.now().minusDays(1);
        LocalDateTime ini = dia.atStartOfDay();
        mt_TareaTramo t1 = abierto(a, ini.plusHours(9));
        t1.setFin(ini.plusHours(11));
        mt_TareaTramo t2 = abierto(b, ini.plusHours(11));
        t2.setFin(ini.plusHours(12));
        // Empezó la víspera: solo cuentan las 2 horas del día pedido
        mt_TareaTramo t3 = abierto(a, ini.minusHours(2));
        t3.setFin(ini.plusHours(2));
        when(tramos.solapados(eq(7), any(), any())).thenReturn(List.of(t3, t1, t2));

        TiempoDTO.Resumen r = servicio.resumen(7, dia, dia);

        assertThat(r.getSegundosTotales()).isEqualTo(5 * 3600);
        assertThat(r.getTareas()).hasSize(2);
        assertThat(r.getTareas().get(0).getTareaId()).isEqualTo(10L);
        assertThat(r.getTareas().get(0).getSegundos()).isEqualTo(4 * 3600);
    }

    @Test
    void un_rango_invertido_o_enorme_se_rechaza() {
        LocalDate hoy = LocalDate.now();

        assertThatThrownBy(() -> servicio.resumen(7, hoy, hoy.minusDays(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servicio.resumen(7, hoy.minusDays(1000), hoy)).isInstanceOf(IllegalArgumentException.class);
    }
}
