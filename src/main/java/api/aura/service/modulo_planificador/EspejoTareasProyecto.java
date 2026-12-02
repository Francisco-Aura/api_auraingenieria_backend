package api.aura.service.modulo_planificador;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Pide que las copias de las tareas de un proyecto en la gestión de tareas se pongan al día. Se hace DESPUÉS de confirmar lo que se
 * estaba guardando y en su propia transacción: un fallo al copiar se anota, nunca impide crear ni cambiar el proyecto, y la siguiente
 * vez que se toque el proyecto (o al arrancar) se repara solo. Varias peticiones del mismo proyecto en una transacción son una sola.
 */
@Component
@RequiredArgsConstructor
public class EspejoTareasProyecto {

    private static final Logger LOG = LoggerFactory.getLogger("planificador");
    private static final Object PENDIENTES = new Object();

    private final TareasEspejoPort puerto;

    @SuppressWarnings("unchecked")
    public void pedir(String proyectoId) {
        if (proyectoId == null || proyectoId.isBlank()) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            ejecutar(proyectoId);
            return;
        }
        Set<String> pendientes = (Set<String>) TransactionSynchronizationManager.getResource(PENDIENTES);
        if (pendientes == null) {
            Set<String> nuevos = new LinkedHashSet<>();
            TransactionSynchronizationManager.bindResource(PENDIENTES, nuevos);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    nuevos.forEach(EspejoTareasProyecto.this::ejecutar);
                }

                @Override
                public void afterCompletion(int estado) {
                    TransactionSynchronizationManager.unbindResourceIfPossible(PENDIENTES);
                }
            });
            pendientes = nuevos;
        }
        pendientes.add(proyectoId);
    }

    /** Dos peticiones a la vez pueden chocar con el índice único de la copia: la segunda vuelve a mirar y ya la encuentra. */
    void ejecutar(String proyectoId) {
        try {
            try {
                puerto.sincronizar(proyectoId);
            } catch (DataAccessException e) {
                puerto.sincronizar(proyectoId);
            }
        } catch (RuntimeException e) {
            LOG.error("No se pudieron poner al día las tareas del proyecto {} en la gestión de tareas: {}", proyectoId, e.toString());
        }
    }
}
