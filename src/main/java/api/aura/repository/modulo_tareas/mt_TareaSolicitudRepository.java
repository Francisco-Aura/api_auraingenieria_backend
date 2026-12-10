package api.aura.repository.modulo_tareas;

import api.aura.entity.modulo_tareas.mt_TareaSolicitud;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface mt_TareaSolicitudRepository extends JpaRepository<mt_TareaSolicitud, Long> {

    /** Solicitudes de un usuario sobre un día, de la más reciente a la más antigua. */
    List<mt_TareaSolicitud> findByUsuarioIdAndDiaOrderByCreadaElDescIdDesc(Integer usuarioId, LocalDate dia);

    /** Las de un estado, de la más antigua a la más reciente. */
    List<mt_TareaSolicitud> findByEstadoOrderByCreadaElAscIdAsc(String estado);

    List<mt_TareaSolicitud> findByUsuarioIdAndEstadoOrderByCreadaElAscIdAsc(Integer usuarioId, String estado);

    long countByEstado(String estado);

    boolean existsByTramoIdAndTipoAndEstado(Long tramoId, String tipo, String estado);

    /** La solicitud, bloqueada hasta el final de la transacción: no se resuelve dos veces. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM mt_TareaSolicitud s WHERE s.id = :id")
    Optional<mt_TareaSolicitud> bloquear(@Param("id") Long id);
}
