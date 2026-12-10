package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.AnalisisTiempoDTO;
import api.aura.entity.Cliente;
import api.aura.entity.Servicio;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_CosteHora;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaTramo;
import api.aura.repository.ServicioRepository;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_CosteHoraRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TareaTiempoAnalisisServiceTest {

    private static Servicio servicio(String inicio, String fin, Double importe, String baja) {
        Servicio s = new Servicio();
        s.setFechaInicioServicio(Date.valueOf(inicio));
        s.setFechaFinServicio(Date.valueOf(fin));
        s.setImporteFinal(importe);
        if (baja != null) {
            s.setFechaBaja(Date.valueOf(baja));
        }
        return s;
    }

    @Test
    void un_servicio_anual_reparte_su_importe_por_dias() {
        Servicio s = servicio("2026-01-01", "2026-12-31", 3650.0, null);
        double enero = TareaTiempoAnalisisService.ingresoEnRango(s, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));
        assertThat(enero).isCloseTo(310.0, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    void solo_cuenta_la_parte_que_cae_en_el_rango() {
        Servicio s = servicio("2026-01-01", "2026-01-10", 100.0, null);
        assertThat(TareaTiempoAnalisisService.ingresoEnRango(s, LocalDate.of(2026, 1, 6), LocalDate.of(2026, 2, 1)))
                .isCloseTo(50.0, org.assertj.core.data.Offset.offset(0.01));
        assertThat(TareaTiempoAnalisisService.ingresoEnRango(s, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31))).isZero();
    }

    @Test
    void la_baja_acorta_la_vigencia() {
        Servicio s = servicio("2026-01-01", "2026-01-10", 100.0, "2026-01-05");
        // 5 días de vigencia: el importe se reparte entre ellos
        assertThat(TareaTiempoAnalisisService.ingresoEnRango(s, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)))
                .isCloseTo(100.0, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    void una_baja_del_ano_1900_significa_sin_baja() {
        Servicio s = servicio("2026-01-01", "2026-01-10", 100.0, "1900-01-01");
        assertThat(TareaTiempoAnalisisService.ingresoEnRango(s, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 5)))
                .isCloseTo(50.0, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    void sin_trabajador_suma_a_todos_y_reparte_por_dia_y_por_trabajador() {
        mt_TareaTramoRepository tramos = Mockito.mock(mt_TareaTramoRepository.class);
        mt_TareaRepository tareas = Mockito.mock(mt_TareaRepository.class);
        TareaTiempoAnalisisService servicio = new TareaTiempoAnalisisService(
                tramos, tareas, Mockito.mock(ServicioRepository.class), Mockito.mock(mt_CosteHoraRepository.class),
                Mockito.mock(UsuarioRepository.class));

        mt_Tarea tarea = new mt_Tarea();
        tarea.setId(1L);
        tarea.setTitulo("Tarea");
        Usuario ana = new Usuario();
        ana.setId(7);
        ana.setNombre("Ana");
        Usuario luis = new Usuario();
        luis.setId(8);
        luis.setNombre("Luis");
        LocalDateTime base = LocalDateTime.of(2026, 3, 10, 23, 0);
        mt_TareaTramo cruzaMedianoche = mt_TareaTramo.builder().tarea(tarea).usuario(ana).inicio(base).fin(base.plusHours(2)).build();
        mt_TareaTramo otroDia = mt_TareaTramo.builder().tarea(tarea).usuario(luis)
                .inicio(base.plusDays(1).withHour(9)).fin(base.plusDays(1).withHour(10)).build();
        Mockito.when(tramos.solapadosDeTodos(Mockito.any(), Mockito.any())).thenReturn(List.of(cruzaMedianoche, otroDia));

        AnalisisTiempoDTO.Analisis a = servicio.analizar(null, LocalDate.of(2026, 3, 10), LocalDate.of(2026, 3, 12));

        assertThat(a.getSegundosTotales()).isEqualTo(3 * 3600);
        assertThat(a.getDias()).extracting(AnalisisTiempoDTO.PorDia::getSegundos).containsExactly(3600L, 7200L, 0L);
        assertThat(a.getTrabajadores()).extracting(AnalisisTiempoDTO.PorTrabajador::getNombre).containsExactly("Ana", "Luis");
        assertThat(a.getTrabajadores().get(0).getSegundos()).isEqualTo(7200L);
        assertThat(a.getTrabajadores().get(0).getCategorias()).hasSize(1);
        assertThat(a.getTrabajadores().get(0).getCategorias().get(0).getSegundos()).isEqualTo(7200L);
    }

    private static Usuario usuario(int id, String nombre) {
        Usuario u = new Usuario();
        u.setId(id);
        u.setNombre(nombre);
        return u;
    }

    private static mt_Tarea tarea(long id, Cliente cliente) {
        mt_Tarea t = new mt_Tarea();
        t.setId(id);
        t.setTitulo("Tarea " + id);
        t.setClienteRelacionado(cliente);
        return t;
    }

    private static mt_TareaTramo tramo(mt_Tarea tarea, Usuario usuario, int horaInicio, int horaFin) {
        LocalDateTime dia = LocalDateTime.of(2026, 3, 3, 0, 0);
        return mt_TareaTramo.builder().tarea(tarea).usuario(usuario)
                .inicio(dia.withHour(horaInicio)).fin(dia.withHour(horaFin)).build();
    }

    @Test
    void la_rentabilidad_por_trabajador_reparte_el_ingreso_por_horas_y_deja_aparte_lo_que_no_tiene_cliente_ni_coste() {
        mt_TareaTramoRepository tramos = Mockito.mock(mt_TareaTramoRepository.class);
        ServicioRepository servicios = Mockito.mock(ServicioRepository.class);
        mt_CosteHoraRepository costes = Mockito.mock(mt_CosteHoraRepository.class);
        TareaTiempoAnalisisService servicio = new TareaTiempoAnalisisService(
                tramos, Mockito.mock(mt_TareaRepository.class), servicios, costes, Mockito.mock(UsuarioRepository.class));

        Cliente cliente = new Cliente();
        cliente.setId(5);
        cliente.setNombre("Bodega");
        Usuario ana = usuario(7, "Ana");
        Usuario luis = usuario(8, "Luis");
        Usuario carla = usuario(9, "Carla");
        mt_Tarea conCliente = tarea(1, cliente);
        mt_Tarea interna = tarea(2, null);

        // Ana 2 h en el cliente y 1 h interna; Luis 6 h en el cliente; Carla 1 h interna sin coste
        Mockito.when(tramos.solapadosDeTodos(Mockito.any(), Mockito.any())).thenReturn(List.of(
                tramo(conCliente, ana, 9, 11), tramo(interna, ana, 12, 13),
                tramo(conCliente, luis, 9, 15), tramo(interna, carla, 9, 10)));
        Mockito.when(costes.findAllByOrderByUsuarioIdAscDesdeDesc()).thenReturn(List.of(
                mt_CosteHora.builder().usuarioId(7).desde(LocalDate.of(2026, 1, 1)).eurosHora(new BigDecimal("20.00")).build(),
                mt_CosteHora.builder().usuarioId(8).desde(LocalDate.of(2026, 1, 1)).eurosHora(new BigDecimal("10.00")).build()));
        Servicio contrato = servicio("2026-03-01", "2026-03-10", 1000.0, null);
        contrato.setCliente(cliente);
        Mockito.when(servicios.vigentesEntre(Mockito.any(), Mockito.any())).thenReturn(List.of(contrato));

        AnalisisTiempoDTO.RentabilidadTrabajadores r =
                servicio.rentabilidadTrabajadores(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10));

        // Más horas primero: Luis 6 h, Ana 3 h, Carla 1 h
        assertThat(r.getTrabajadores()).extracting(AnalisisTiempoDTO.TrabajadorRentabilidad::getNombre)
                .containsExactly("Luis", "Ana", "Carla");
        AnalisisTiempoDTO.TrabajadorRentabilidad luisR = r.getTrabajadores().get(0);
        assertThat(luisR.getIngresos()).isEqualTo(750.0);
        assertThat(luisR.getCoste()).isEqualTo(60.0);

        AnalisisTiempoDTO.TrabajadorRentabilidad anaR = r.getTrabajadores().get(1);
        assertThat(anaR.getSegundos()).isEqualTo(3 * 3600);
        assertThat(anaR.getIngresos()).isEqualTo(250.0);
        assertThat(anaR.getCoste()).isEqualTo(60.0);
        // La línea sin cliente va la última y no aporta ingreso, solo coste
        assertThat(anaR.getClientes()).extracting(AnalisisTiempoDTO.ClienteDeTrabajador::getNombre)
                .containsExactly("Bodega", "Sin cliente");
        assertThat(anaR.getClientes().get(1).getIngresos()).isZero();
        assertThat(anaR.getClientes().get(1).getCoste()).isEqualTo(20.0);

        AnalisisTiempoDTO.TrabajadorRentabilidad carlaR = r.getTrabajadores().get(2);
        assertThat(carlaR.getCoste()).isZero();
        assertThat(carlaR.getSegundosSinCoste()).isEqualTo(3600L);
    }
}
