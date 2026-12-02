package api.aura.service.modulo_planificador;

import api.aura.entity.modulo_planificador.pl_Meta;
import api.aura.entity.modulo_planificador.pl_Proyecto;
import api.aura.repository.modulo_planificador.pl_MetaRepository;
import api.aura.repository.modulo_planificador.pl_ProyectoRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Una sola vez por base de datos: crea en la gestión de tareas las copias de las tareas de los proyectos que ya había. Corre después de
 * los scripts de BBDD (que crean las columnas de enlace); si algún proyecto falla, se anota y se reintenta al siguiente arranque. Se
 * enciende con {@code planificador.espejo-tareas-relleno=true}.
 */
@Component
@ConditionalOnProperty(name = "planificador.espejo-tareas-relleno", havingValue = "true")
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
@RequiredArgsConstructor
public class EspejoTareasRelleno implements ApplicationRunner {

    public static final String CLAVE = "espejo_tareas_relleno_v1";

    private final pl_ProyectoRepository proyectos;
    private final pl_MetaRepository meta;
    private final TareasEspejoPort puerto;

    @Override
    public void run(ApplicationArguments args) {
        try {
            rellenar();
        } catch (RuntimeException e) {
            LoggerFactory.getLogger("planificador").error("No se pudieron copiar las tareas de los proyectos a la gestión de tareas: {}", e.toString());
        }
    }

    /** Devuelve cuántos proyectos ha copiado. Cada uno va en su transacción: uno que falle no deshace los demás. */
    public int rellenar() {
        if (meta.existsById(CLAVE)) {
            return 0;
        }
        int copiados = 0;
        int fallidos = 0;
        for (pl_Proyecto p : proyectos.findByEliminadoElIsNullOrderByCreadoElAsc()) {
            try {
                puerto.sincronizar(p.getId());
                copiados++;
            } catch (RuntimeException e) {
                fallidos++;
                LoggerFactory.getLogger("planificador").error("No se pudieron copiar las tareas del proyecto {}: {}", p.getId(), e.toString());
            }
        }
        if (fallidos == 0) {
            meta.save(new pl_Meta(CLAVE, "ok"));
        }
        LoggerFactory.getLogger("planificador").info("Tareas de {} proyectos copiadas a la gestión de tareas ({} con error)", copiados, fallidos);
        return copiados;
    }
}
