package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.PresupuestoTiempoDTO;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;

class TareaTiempoPresupuestoServiceTest {

    @Test
    void la_jornada_es_de_35_horas_en_verano_y_41_el_resto_del_ano() {
        assertThat(TareaTiempoPresupuestoService.horasSemana(LocalDate.of(2026, 7, 15))).isEqualTo(35);
        assertThat(TareaTiempoPresupuestoService.horasSemana(LocalDate.of(2026, 7, 1))).isEqualTo(35);
        assertThat(TareaTiempoPresupuestoService.horasSemana(LocalDate.of(2026, 9, 15))).isEqualTo(35);
        assertThat(TareaTiempoPresupuestoService.horasSemana(LocalDate.of(2026, 6, 30))).isEqualTo(41);
        assertThat(TareaTiempoPresupuestoService.horasSemana(LocalDate.of(2026, 9, 16))).isEqualTo(41);
        assertThat(TareaTiempoPresupuestoService.horasSemana(LocalDate.of(2026, 12, 1))).isEqualTo(41);
        assertThat(TareaTiempoPresupuestoService.horasDia(LocalDate.of(2026, 7, 15))).isEqualTo(7);
    }

    @Test
    void las_horas_laborables_no_cuentan_fines_de_semana_ni_festivos() {
        // Semana del 12 al 18 de enero de 2026, sin festivos: 5 días de 8,2 h
        assertThat(TareaTiempoPresupuestoService.horasLaborables(LocalDate.of(2026, 1, 12), LocalDate.of(2026, 1, 18), Set.of()))
                .isCloseTo(41.0, offset(0.001));
        // Con un festivo entre semana, un día menos
        assertThat(TareaTiempoPresupuestoService.horasLaborables(LocalDate.of(2026, 1, 12), LocalDate.of(2026, 1, 18),
                Set.of(LocalDate.of(2026, 1, 14)))).isCloseTo(32.8, offset(0.001));
        assertThat(TareaTiempoPresupuestoService.diasLaborables(LocalDate.of(2026, 1, 12), LocalDate.of(2026, 1, 18), Set.of())).isEqualTo(5);
        // Rango vacío
        assertThat(TareaTiempoPresupuestoService.horasLaborables(LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 1), Set.of())).isZero();
    }

    @Test
    void el_estado_avisa_a_partir_del_90_y_excede_por_encima_del_100() {
        assertThat(TareaTiempoPresupuestoService.estado(0.5)).isEqualTo("OK");
        assertThat(TareaTiempoPresupuestoService.estado(0.9)).isEqualTo("AJUSTADO");
        assertThat(TareaTiempoPresupuestoService.estado(1.0)).isEqualTo("AJUSTADO");
        assertThat(TareaTiempoPresupuestoService.estado(1.01)).isEqualTo("EXCEDE");
    }

    @Test
    void el_registro_avisa_por_debajo_del_80_y_excede_por_encima_del_100() {
        assertThat(TareaTiempoPresupuestoService.estadoRegistro(null)).isEqualTo("SIN_DATOS");
        assertThat(TareaTiempoPresupuestoService.estadoRegistro(0.1)).isEqualTo("POCO");
        assertThat(TareaTiempoPresupuestoService.estadoRegistro(0.79)).isEqualTo("POCO");
        assertThat(TareaTiempoPresupuestoService.estadoRegistro(0.8)).isEqualTo("COMPLETO");
        assertThat(TareaTiempoPresupuestoService.estadoRegistro(1.0)).isEqualTo("COMPLETO");
        assertThat(TareaTiempoPresupuestoService.estadoRegistro(1.01)).isEqualTo("EXCEDE");
    }

    @Test
    void los_nombres_se_comparan_sin_mayusculas_ni_tildes() {
        assertThat(TareaTiempoPresupuestoService.normalizar("  Gestión   ENERGÉTICA ")).isEqualTo("gestion energetica");
        assertThat(TareaTiempoPresupuestoService.normalizar(null)).isNull();
    }

    @Test
    void el_producto_decide_la_categoria_si_solo_hay_una() {
        Map<String, Set<Long>> porNombre = Map.of("telemedida", Set.of(3L));
        Map<String, Set<Long>> porSub = Map.of("switching", Set.of(1L), "facturacion", Set.of(1L, 2L, 3L));

        assertThat(TareaTiempoPresupuestoService.categoriaDeServicio("telemedida", porNombre, porSub)).isEqualTo(3L);
        assertThat(TareaTiempoPresupuestoService.categoriaDeServicio("switching", porNombre, porSub)).isEqualTo(1L);
        // Una subcategoría que existe en varias categorías no decide nada
        assertThat(TareaTiempoPresupuestoService.categoriaDeServicio("facturacion", porNombre, porSub)).isZero();
        assertThat(TareaTiempoPresupuestoService.categoriaDeServicio("desconocido", porNombre, porSub)).isZero();
        assertThat(TareaTiempoPresupuestoService.categoriaDeServicio(null, porNombre, porSub)).isZero();
    }

    @Test
    void elImporteDeUnProyectoSumaLosCambiosDelContrato() {
        Map<String, Object> base = Map.of("importe_total", 50000);
        java.util.List<Map<String, Object>> cambios = java.util.List.of(Map.of("impact", 2500.5), Map.of("impact", "-1000"));
        assertThat(TareaTiempoPresupuestoService.importeVigente(base, cambios)).isEqualTo(51500.5, offset(0.001));
        assertThat(TareaTiempoPresupuestoService.importeVigente(Map.of(), null)).isZero();
        assertThat(TareaTiempoPresupuestoService.importeVigente(Map.of("importe_total", "abc"), null)).isZero();
    }

    @Test
    void quienNoEsAdminSoloVeSuJornadaSinClientesNiTarifas() {
        PresupuestoTiempoDTO.ClienteGrupo cliente = new PresupuestoTiempoDTO.ClienteGrupo(1, "Cliente", 1L, "Telemedida", 1000, 500, 300,
                3600, 0, 20.0, 50.0, 40.0, 0.6, 600.0, "OK", 2.0, 10.0, 1.5);
        PresupuestoTiempoDTO.Trabajador yo = new PresupuestoTiempoDTO.Trabajador(7, "YO", 3600, 100, 200, 0.5, 3600, 10, 0.4, "POCO", 7200, 40, 0.5, "POCO");
        PresupuestoTiempoDTO.Trabajador otro = new PresupuestoTiempoDTO.Trabajador(8, "OTRO", 7200, 100, 200, 0.5, 7200, 10, 0.8, "COMPLETO", 7200, 40, 0.9, "COMPLETO");
        PresupuestoTiempoDTO.Presupuesto completo = new PresupuestoTiempoDTO.Presupuesto(2026, LocalDate.of(2026, 12, 9), 1800, 1700, 15,
                java.util.List.of(cliente), java.util.List.of(yo, otro));

        PresupuestoTiempoDTO.Presupuesto visto = TareaTiempoPresupuestoService.soloTrabajador(completo, 7);

        assertThat(visto.getClientes()).isEmpty();
        assertThat(visto.getTrabajadores()).extracting(PresupuestoTiempoDTO.Trabajador::getNombre).containsExactly("YO");
        assertThat(visto.getAnio()).isEqualTo(2026);
    }
}
