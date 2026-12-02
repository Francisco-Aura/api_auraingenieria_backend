package api.aura.repository.modulo_tareas;

import api.aura.entity.modulo_tareas.mt_TareaAjuste;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface mt_TareaAjusteRepository extends JpaRepository<mt_TareaAjuste, Long> {

    /** Ajustes del tiempo de un usuario en un día, del más reciente al más antiguo. */
    List<mt_TareaAjuste> findByUsuarioIdAndDiaOrderByCreadoElDescIdDesc(Integer usuarioId, LocalDate dia);
}
