package api.aura.repository.modulo_tareas;

import api.aura.entity.modulo_tareas.mt_TareaRepetitiva;
import org.springframework.data.jpa.repository.JpaRepository;

public interface mt_TareaRepetitivaRepository extends JpaRepository<mt_TareaRepetitiva, mt_TareaRepetitiva.Clave> {
}
