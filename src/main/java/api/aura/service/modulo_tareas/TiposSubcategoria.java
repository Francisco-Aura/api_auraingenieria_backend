package api.aura.service.modulo_tareas;

import api.aura.entity.modulo_tareas.mt_TipoTrabajo;
import api.aura.repository.modulo_tareas.mt_TipoTrabajoRepository;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;

/**
 * Tipo de trabajo de cada subcategoría dentro de cada categoría: GENERAL (repetitivo, siempre ocurre) o EVENTUAL (específico). Se lee de la
 * base una vez por minuto: sirve a las listas de tareas, que preguntan por cada tarea.
 */
@Component
public class TiposSubcategoria {

    static final long VIGENCIA_MS = 60_000;

    private final mt_TipoTrabajoRepository repositorio;
    private volatile Set<String> generales = Set.of();
    private volatile long cargadoEn = 0;

    public TiposSubcategoria(mt_TipoTrabajoRepository repositorio) {
        this.repositorio = repositorio;
    }

    /** GENERAL o EVENTUAL. Sin categoría o sin subcategoría, EVENTUAL. */
    public String de(Long categoriaId, Long subcategoriaId) {
        return esGeneral(categoriaId, subcategoriaId) ? mt_TipoTrabajo.GENERAL : mt_TipoTrabajo.EVENTUAL;
    }

    public boolean esGeneral(Long categoriaId, Long subcategoriaId) {
        if (categoriaId == null || subcategoriaId == null) {
            return false;
        }
        return generales().contains(clave(categoriaId, subcategoriaId));
    }

    /** Fuerza la lectura en la siguiente consulta (tras cambiar los tipos). */
    public void olvidar() {
        cargadoEn = 0;
    }

    private static String clave(Long categoriaId, Long subcategoriaId) {
        return categoriaId + ":" + subcategoriaId;
    }

    private Set<String> generales() {
        long ahora = System.currentTimeMillis();
        if (ahora - cargadoEn > VIGENCIA_MS) {
            Set<String> nuevos = new HashSet<>();
            for (mt_TipoTrabajo t : repositorio.findAll()) {
                if (mt_TipoTrabajo.GENERAL.equals(t.getTipo())) {
                    nuevos.add(clave(t.getCategoriaId(), t.getSubcategoriaId()));
                }
            }
            generales = Set.copyOf(nuevos);
            cargadoEn = ahora;
        }
        return generales;
    }
}
