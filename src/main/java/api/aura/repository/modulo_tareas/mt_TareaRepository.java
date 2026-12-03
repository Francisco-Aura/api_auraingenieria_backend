package api.aura.repository.modulo_tareas;

import api.aura.entity.modulo_tareas.mt_Tarea;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface mt_TareaRepository extends JpaRepository<mt_Tarea, Long> {

    List<mt_Tarea> findByUsuarioAsignado_Id(Integer usuarioId);

    /** Tareas sin completar del usuario cuyo vencimiento ya pasó. */
    @Query("SELECT t FROM mt_Tarea t WHERE t.usuarioAsignado.id = :usuarioId AND t.estado.estadoFinal = false "
         + "AND t.fechaVencimiento < :ahora ORDER BY t.fechaVencimiento")
    List<mt_Tarea> vencidasDe(@Param("usuarioId") Integer usuarioId, @Param("ahora") LocalDateTime ahora);

    /** Tareas sin completar de cualquier trabajador cuyo vencimiento ya pasó. */
    @Query("SELECT t FROM mt_Tarea t WHERE t.usuarioAsignado IS NOT NULL AND t.estado.estadoFinal = false "
         + "AND t.fechaVencimiento < :ahora ORDER BY t.fechaVencimiento")
    List<mt_Tarea> vencidasDeTodos(@Param("ahora") LocalDateTime ahora);

    /** Tareas de cualquier trabajador completadas entre dos instantes. */
    @Query("SELECT t FROM mt_Tarea t WHERE t.usuarioAsignado IS NOT NULL AND t.estado.estadoFinal = true "
         + "AND t.fechaFinalizacion >= :desde AND t.fechaFinalizacion < :hasta")
    List<mt_Tarea> completadasEntreTodos(@Param("desde") LocalDateTime desde, @Param("hasta") LocalDateTime hasta);

    /** Tareas del usuario completadas entre dos instantes. */
    @Query("SELECT t FROM mt_Tarea t WHERE t.usuarioAsignado.id = :usuarioId AND t.estado.estadoFinal = true "
         + "AND t.fechaFinalizacion >= :desde AND t.fechaFinalizacion < :hasta")
    List<mt_Tarea> completadasEntre(@Param("usuarioId") Integer usuarioId, @Param("desde") LocalDateTime desde,
                                    @Param("hasta") LocalDateTime hasta);


    /**
     * La tarea «actividad» abierta de una persona: la de su categoría, subcategoría y cliente (sin cliente si es nulo) que no se ha
     * completado y no tiene vencimiento ni repetición, así que no es una tarea normal que casualmente comparta subcategoría.
     */
    @Query("""
            SELECT t FROM mt_Tarea t
            WHERE t.usuarioAsignado.id = :usuarioId
              AND t.categoria.id = :categoriaId
              AND t.subcategoria.id = :subcategoriaId
              AND ((:clienteId IS NULL AND t.clienteRelacionado IS NULL) OR t.clienteRelacionado.id = :clienteId)
              AND t.tareaProyectoId IS NULL
              AND t.fechaVencimiento IS NULL
              AND t.repetir IS NULL
              AND (t.estado IS NULL OR t.estado.estadoFinal = false)
            ORDER BY t.id
            """)
    List<mt_Tarea> buscarActividad(@Param("usuarioId") Integer usuarioId, @Param("categoriaId") Long categoriaId,
            @Param("subcategoriaId") Long subcategoriaId, @Param("clienteId") Integer clienteId);

    /** La tarea repetitiva compartida (sin persona asignada) y abierta de una categoría y subcategoría, de un cliente o sin cliente. */
    @Query("""
            SELECT t FROM mt_Tarea t
            WHERE t.usuarioAsignado IS NULL
              AND t.categoria.id = :categoriaId
              AND t.subcategoria.id = :subcategoriaId
              AND ((:clienteId IS NULL AND t.clienteRelacionado IS NULL AND t.clientePotencialNombre IS NULL) OR t.clienteRelacionado.id = :clienteId)
              AND t.tareaProyectoId IS NULL
              AND t.fechaVencimiento IS NULL
              AND t.repetir IS NULL
              AND (t.estado IS NULL OR t.estado.estadoFinal = false)
            ORDER BY t.id
            """)
    List<mt_Tarea> buscarCompartida(@Param("categoriaId") Long categoriaId, @Param("subcategoriaId") Long subcategoriaId,
            @Param("clienteId") Integer clienteId);

    /** Las tareas sin persona asignada que no vienen de un proyecto: entre ellas están las compartidas. */
    List<mt_Tarea> findByUsuarioAsignadoIsNullAndTareaProyectoIdIsNull();

    List<mt_Tarea> findByClienteRelacionado_Id(Integer clienteId);

    /** Las tareas que vienen de un proyecto del Planificador (las copias y las que se conservaron al borrarse su tarea). */
    List<mt_Tarea> findByProyectoId(String proyectoId);

    long countByUsuarioAsignado_IdAndEstado_EstadoFinalFalse(Integer usuarioId);

    List<mt_Tarea> findByEstado_EstadoFinalFalseAndFechaVencimientoBefore(LocalDateTime fecha);

    List<mt_Tarea> findByEstado_EstadoFinalFalseAndFechaVencimientoBetween(LocalDateTime desde, LocalDateTime hasta);

    List<mt_Tarea> findByUsuarioAsignado_IdAndEstado_EstadoFinalFalseAndFechaVencimientoBetween(Integer usuarioId, LocalDateTime desde, LocalDateTime hasta);

    // Tareas con notificación activa que vencen en la próxima hora y no han sido
    // notificadas aún
    @Query("SELECT t FROM mt_Tarea t WHERE t.notificar = true " +
            "AND t.estado.estadoFinal = false " +
            "AND t.fechaVencimiento BETWEEN :desde AND :hasta " +
            "AND (t.notificadoProximoVencimiento = false OR t.notificadoProximoVencimiento IS NULL)")
    List<mt_Tarea> findTareasParaNotificarVencimiento(@Param("desde") LocalDateTime desde,
            @Param("hasta") LocalDateTime hasta);

    // «Repetir»: ¿existe ya la siguiente repetición (mismo título, cliente, persona asignada
    // y vencimiento)? Sin la persona, la serie de otro usuario con el mismo título y fecha
    // (p. ej. un «Informe semanal» para cada comercial) cortaba esta sin avisar
    @Query("""
            SELECT COUNT(t) FROM mt_Tarea t
            WHERE t.id <> :idOrigen
              AND t.titulo = :titulo
              AND t.fechaVencimiento = :fechaVencimiento
              AND ((:clienteId IS NULL AND t.clienteRelacionado IS NULL) OR t.clienteRelacionado.id = :clienteId)
              AND ((:usuarioId IS NULL AND t.usuarioAsignado IS NULL) OR t.usuarioAsignado.id = :usuarioId)
            """)
    long contarRepeticiones(@Param("idOrigen") Long idOrigen, @Param("titulo") String titulo,
            @Param("fechaVencimiento") LocalDateTime fechaVencimiento, @Param("clienteId") Integer clienteId,
            @Param("usuarioId") Integer usuarioId);

    @Query("""
            SELECT t
            FROM mt_Tarea t
            LEFT JOIN t.subcategoria sc
            WHERE t.clienteRelacionado.id = :clienteId
              AND (
                    UPPER(COALESCE(sc.codigo, '')) = 'INCID'
                    OR UPPER(COALESCE(sc.nombre, '')) LIKE 'INCIDEN%'
              )
            ORDER BY COALESCE(t.fechaVencimiento, t.fechaCreacion) DESC
            """)
    List<mt_Tarea> findIncidenciasByClienteId(@Param("clienteId") Integer clienteId);

    // Reinicio diario de flags de notificación de vencimiento: mismo criterio que el
    // filtrado en Java que sustituye (notificadoProximoVencimiento = true y tarea no
    // finalizada, tratando estado nulo como "no finalizada"), pero como UPDATE directo
    // en lugar de cargar todas las tareas a memoria.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    // Solo las que vencen después de la ventana de aviso (ahora + 1 h): una tarea ya
    // avisada que vence de madrugada se volvía a avisar justo después de las 00:01.
    @Query("UPDATE mt_Tarea t SET t.notificadoProximoVencimiento = false " +
            "WHERE t.notificadoProximoVencimiento = true " +
            "AND t.fechaVencimiento > :finVentanaAviso " +
            "AND (t.estado IS NULL OR t.estado.estadoFinal = false)")
    int reiniciarFlagsNotificacionVencimiento(@Param("finVentanaAviso") LocalDateTime finVentanaAviso);

    /**
     * Bloquea la fila de la tarea hasta el fin de la transacción (antes de eliminarla o
     * de cambiar su estado): dos peticiones a la vez sobre la misma tarea van por turno.
     */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("SELECT t.id FROM mt_Tarea t WHERE t.id = :id")
    java.util.Optional<Long> bloquear(@org.springframework.data.repository.query.Param("id") Long id);
}
