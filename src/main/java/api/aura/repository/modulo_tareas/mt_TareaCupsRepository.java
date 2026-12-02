package api.aura.repository.modulo_tareas;

import api.aura.entity.modulo_tareas.mt_TareaCups;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface mt_TareaCupsRepository extends JpaRepository<mt_TareaCups, Long> {

    /** CUPS trabajados en una tarea, los más recientes primero. */
    @Query("SELECT c FROM mt_TareaCups c JOIN FETCH c.usuario WHERE c.tarea.id = :tareaId ORDER BY c.fecha DESC, c.id DESC")
    List<mt_TareaCups> deLaTarea(@Param("tareaId") Long tareaId);

    boolean existsByTarea_IdAndCupsAndUsuario_IdAndFecha(Long tareaId, String cups, Integer usuarioId, LocalDate fecha);

    /** Trabajo hecho sobre un CUPS (de cualquier tarea), con tarea y persona, los más recientes primero. */
    @Query("SELECT c FROM mt_TareaCups c JOIN FETCH c.tarea JOIN FETCH c.usuario WHERE c.cups = :cups ORDER BY c.fecha DESC, c.id DESC")
    List<mt_TareaCups> deUnCups(@Param("cups") String cups);

    /** Lo mismo, solo lo que marcó una persona. */
    @Query("SELECT c FROM mt_TareaCups c JOIN FETCH c.tarea JOIN FETCH c.usuario WHERE c.cups = :cups AND c.usuario.id = :usuarioId ORDER BY c.fecha DESC, c.id DESC")
    List<mt_TareaCups> deUnCupsDe(@Param("cups") String cups, @Param("usuarioId") Integer usuarioId);
}
