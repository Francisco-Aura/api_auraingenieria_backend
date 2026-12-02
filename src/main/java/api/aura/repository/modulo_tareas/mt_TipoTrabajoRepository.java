package api.aura.repository.modulo_tareas;

import api.aura.entity.modulo_tareas.mt_TipoTrabajo;
import org.springframework.data.jpa.repository.JpaRepository;

public interface mt_TipoTrabajoRepository extends JpaRepository<mt_TipoTrabajo, mt_TipoTrabajo.Clave> {
}
