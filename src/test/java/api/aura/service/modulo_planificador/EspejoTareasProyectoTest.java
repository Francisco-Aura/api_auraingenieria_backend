package api.aura.service.modulo_planificador;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/** Las copias se piden cuando lo guardado ya está confirmado, una sola vez por proyecto, y un fallo nunca llega a quien guardaba. */
class EspejoTareasProyectoTest {

    private static class PuertoDePrueba implements TareasEspejoPort {
        final List<String> pedidos = new ArrayList<>();
        int fallosSeguidos;
        RuntimeException fallo;

        @Override
        public void sincronizar(String proyectoId) {
            pedidos.add(proyectoId);
            if (fallo != null && (fallosSeguidos < 0 || fallosSeguidos-- > 0)) {
                throw fallo;
            }
        }
    }

    private final PuertoDePrueba puerto = new PuertoDePrueba();
    private final EspejoTareasProyecto espejo = new EspejoTareasProyecto(puerto);

    @AfterEach
    void limpiar() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    /** Termina la «transacción» de la prueba: lo que se pidió se ejecuta al confirmar. */
    private void confirmar() {
        List<TransactionSynchronization> sincronizaciones = new ArrayList<>(TransactionSynchronizationManager.getSynchronizations());
        sincronizaciones.forEach(TransactionSynchronization::afterCommit);
        sincronizaciones.forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void sin_transaccion_se_pide_al_momento() {
        espejo.pedir("p1");

        assertThat(puerto.pedidos).containsExactly("p1");
    }

    @Test
    void dentro_de_una_transaccion_espera_a_que_se_confirme() {
        TransactionSynchronizationManager.initSynchronization();

        espejo.pedir("p1");
        assertThat(puerto.pedidos).isEmpty();

        confirmar();
        assertThat(puerto.pedidos).containsExactly("p1");
    }

    @Test
    void varias_peticiones_del_mismo_proyecto_son_una_y_cada_proyecto_la_suya() {
        TransactionSynchronizationManager.initSynchronization();

        espejo.pedir("p1");
        espejo.pedir("p2");
        espejo.pedir("p1");
        espejo.pedir("p1");
        confirmar();

        assertThat(puerto.pedidos).containsExactly("p1", "p2");
    }

    @Test
    void si_la_transaccion_se_deshace_no_se_pide_nada() {
        TransactionSynchronizationManager.initSynchronization();

        espejo.pedir("p1");
        TransactionSynchronizationManager.getSynchronizations().forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        TransactionSynchronizationManager.clearSynchronization();

        assertThat(puerto.pedidos).isEmpty();
    }

    @Test
    void una_transaccion_nueva_no_arrastra_lo_de_la_anterior() {
        TransactionSynchronizationManager.initSynchronization();
        espejo.pedir("p1");
        confirmar();

        TransactionSynchronizationManager.initSynchronization();
        espejo.pedir("p2");
        confirmar();

        assertThat(puerto.pedidos).containsExactly("p1", "p2");
    }

    @Test
    void un_proyecto_sin_id_no_pide_nada() {
        espejo.pedir(null);
        espejo.pedir(" ");

        assertThat(puerto.pedidos).isEmpty();
    }

    @Test
    void un_fallo_se_anota_y_no_llega_a_quien_guardaba() {
        puerto.fallo = new IllegalStateException("la base de datos no responde");
        puerto.fallosSeguidos = -1;

        assertThatCode(() -> espejo.pedir("p1")).doesNotThrowAnyException();
    }

    @Test
    void si_choca_con_la_copia_de_otra_peticion_lo_vuelve_a_intentar_una_vez() {
        puerto.fallo = new DataIntegrityViolationException("uk_tarea_tarea_proyecto");
        puerto.fallosSeguidos = 1;

        espejo.pedir("p1");

        assertThat(puerto.pedidos).containsExactly("p1", "p1");
    }
}
