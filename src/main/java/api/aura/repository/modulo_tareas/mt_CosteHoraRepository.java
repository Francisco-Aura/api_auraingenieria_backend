package api.aura.repository.modulo_tareas;

import api.aura.entity.modulo_tareas.mt_CosteHora;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface mt_CosteHoraRepository extends JpaRepository<mt_CosteHora, Long> {

    /** Todos los costes, de cada usuario del más reciente al más antiguo. */
    List<mt_CosteHora> findAllByOrderByUsuarioIdAscDesdeDesc();

    Optional<mt_CosteHora> findByUsuarioIdAndDesde(Integer usuarioId, LocalDate desde);
}
