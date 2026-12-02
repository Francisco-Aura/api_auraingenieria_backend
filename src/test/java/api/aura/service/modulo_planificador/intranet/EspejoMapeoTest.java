package api.aura.service.modulo_planificador.intranet;

import api.aura.entity.modulo_planificador.pl_Proyecto;
import api.aura.entity.modulo_planificador.pl_TareaProyecto;
import api.aura.service.modulo_planificador.intranet.EspejoMapeo.ClienteProyecto;
import api.aura.service.modulo_tareas.TareaEspejoService.Datos;
import api.aura.service.modulo_tareas.TareaEspejoService.Situacion;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** Qué toma la copia de cada tarea del proyecto en la gestión de tareas. */
class EspejoMapeoTest {

    private static pl_TareaProyecto tarea(String fase) {
        pl_TareaProyecto t = new pl_TareaProyecto();
        t.setId("t1");
        t.setNombre("Redactar proyecto técnico completo");
        t.setDescripcion("Memoria y planos");
        t.setFase(fase);
        t.setDepartamento("INGENIERÍA");
        t.setInicio(LocalDate.of(2030, 3, 4));
        t.setFin(LocalDate.of(2030, 3, 8));
        return t;
    }

    @Test
    void el_titulo_lleva_el_proyecto_delante() {
        assertThat(EspejoMapeo.titulo("Nave Lorca", "Licencia")).isEqualTo("Nave Lorca: Licencia");
    }

    @Test
    void la_descripcion_lleva_la_fase_delante() {
        pl_TareaProyecto t = tarea("FASE 3 — Proyecto técnico y licencias");
        assertThat(EspejoMapeo.descripcion(t)).isEqualTo("FASE 3 — Proyecto técnico y licencias\n\nMemoria y planos");
        t.setDescripcion("");
        assertThat(EspejoMapeo.descripcion(t)).isEqualTo("FASE 3 — Proyecto técnico y licencias");
        t.setFase("");
        t.setDescripcion("Solo esto");
        assertThat(EspejoMapeo.descripcion(t)).isEqualTo("Solo esto");
    }

    @Test
    void la_subcategoria_sale_de_la_fase() {
        assertThat(EspejoMapeo.subcategoria(tarea("FASE 1 — Estudio y oferta comercial"))).isEqualTo("EST_ENC");
        assertThat(EspejoMapeo.subcategoria(tarea("FASE 2 — Contrato y primera factura (30%)"))).isEqualTo("PRES_CTO");
        assertThat(EspejoMapeo.subcategoria(tarea("FASE 3 — Proyecto técnico y licencias"))).isEqualTo("PROY");
        assertThat(EspejoMapeo.subcategoria(tarea("FASE 4 — Compras, proveedores y coordinación de obra"))).isEqualTo("COT_PROV");
        assertThat(EspejoMapeo.subcategoria(tarea("FASE 5 — Ejecución de obra y dirección"))).isEqualTo("DIR_OBRA");
        assertThat(EspejoMapeo.subcategoria(tarea("FASE 6 — Legalización y trámites"))).isEqualTo("LEGAL");
    }

    @Test
    void la_fase_siete_y_una_fase_que_no_es_de_la_plantilla_no_tienen_subcategoria() {
        assertThat(EspejoMapeo.subcategoria(tarea("FASE 7 — Cierre económico y control de costes"))).isNull();
        assertThat(EspejoMapeo.subcategoria(tarea("Obra civil"))).isNull();
        assertThat(EspejoMapeo.subcategoria(tarea(""))).isNull();
    }

    @Test
    void el_paso_de_la_plantilla_manda_sobre_la_fase() {
        pl_TareaProyecto t = tarea("FASE 3 — Proyecto técnico y licencias");
        t.setSubcategoria("LIC");
        assertThat(EspejoMapeo.subcategoria(t)).isEqualTo("LIC");
    }

    @Test
    void facturar_un_pago_es_facturacion_sea_cual_sea_su_fase() {
        pl_TareaProyecto t = tarea("FASE 2 — Contrato y primera factura (30%)");
        t.setSubcategoria("LIC");
        t.setEtapaPago(0);
        assertThat(EspejoMapeo.subcategoria(t)).isEqualTo("FACT");
    }

    @Test
    void el_estado_del_planificador_se_traduce_y_pausada_es_pendiente() {
        assertThat(EspejoMapeo.situacion("todo")).isEqualTo(Situacion.PENDIENTE);
        assertThat(EspejoMapeo.situacion("paused")).isEqualTo(Situacion.PENDIENTE);
        assertThat(EspejoMapeo.situacion("doing")).isEqualTo(Situacion.EN_CURSO);
        assertThat(EspejoMapeo.situacion("blocked")).isEqualTo(Situacion.BLOQUEADA);
        assertThat(EspejoMapeo.situacion("done")).isEqualTo(Situacion.HECHA);
        assertThat(EspejoMapeo.situacion(null)).isEqualTo(Situacion.PENDIENTE);
    }

    @Test
    void las_fechas_van_de_principio_a_fin_de_dia() {
        assertThat(EspejoMapeo.inicio(LocalDate.of(2030, 3, 4))).isEqualTo(LocalDateTime.of(2030, 3, 4, 0, 0));
        assertThat(EspejoMapeo.vencimiento(LocalDate.of(2030, 3, 8))).isEqualTo(LocalDateTime.of(2030, 3, 8, 23, 59));
    }

    @Test
    void la_fecha_de_finalizacion_solo_cuenta_si_esta_hecha() {
        pl_TareaProyecto t = tarea("FASE 3");
        t.setCompletadaEl(LocalDate.of(2030, 3, 7));
        assertThat(EspejoMapeo.finalizacion(t)).isNull();
        t.setEstado("done");
        assertThat(EspejoMapeo.finalizacion(t)).isEqualTo(LocalDateTime.of(2030, 3, 7, 12, 0));
        t.setCompletadaEl(null);
        assertThat(EspejoMapeo.finalizacion(t)).isNull();
    }

    @Test
    void el_motivo_del_bloqueo_es_el_motivo_o_la_nota() {
        pl_TareaProyecto t = tarea("FASE 3");
        assertThat(EspejoMapeo.motivo(t)).isEmpty();
        t.setNotaEstado("Falta el visado");
        assertThat(EspejoMapeo.motivo(t)).isEqualTo("Falta el visado");
        t.setMotivoEstado("Esperando al ayuntamiento");
        assertThat(EspejoMapeo.motivo(t)).isEqualTo("Esperando al ayuntamiento");
    }

    @Test
    void los_datos_juntan_todo() {
        pl_Proyecto p = new pl_Proyecto();
        p.setNombre("Nave Lorca");
        pl_TareaProyecto t = tarea("FASE 3 — Proyecto técnico y licencias");
        t.setEstado("blocked");
        t.setMotivoEstado("Sin visado");

        Datos d = EspejoMapeo.datos(p, t, new ClienteProyecto(12, "TIKI TAKA"), 5, 9);

        assertThat(d.tareaProyectoId()).isEqualTo("t1");
        assertThat(d.titulo()).isEqualTo("Nave Lorca: Redactar proyecto técnico completo");
        assertThat(d.categoria()).isEqualTo("FV");
        assertThat(d.subcategoria()).isEqualTo("PROY");
        assertThat(d.situacion()).isEqualTo(Situacion.BLOQUEADA);
        assertThat(d.motivoBloqueo()).isEqualTo("Sin visado");
        assertThat(d.clienteId()).isEqualTo(12);
        assertThat(d.clientePotencial()).isEqualTo("TIKI TAKA");
        assertThat(d.asignadoId()).isEqualTo(5);
        assertThat(d.creadorId()).isEqualTo(9);
        assertThat(d.vencimiento()).isEqualTo(LocalDateTime.of(2030, 3, 8, 23, 59));
    }
}
