package api.aura.repository.modulo_tareas;

import api.aura.entity.modulo_tareas.mt_TareaPotencial;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface mt_TareaPotencialRepository extends JpaRepository<mt_TareaPotencial, Long> {

    /** Id de tarea, CIF y nombre del potencial de cada tarea que sigue siendo de un potencial, por orden de creación. */
    @Query("SELECT p.tareaId, p.cif, t.clientePotencialNombre FROM mt_TareaPotencial p, mt_Tarea t "
            + "WHERE t.id = p.tareaId AND t.clientePotencialNombre IS NOT NULL ORDER BY t.id")
    List<Object[]> conNombre();

    /** Id de tarea y CIF (nulo si no tiene) de cada tarea de un potencial con ese nombre, sin contar la indicada. */
    @Query("SELECT t.id, p.cif FROM mt_Tarea t LEFT JOIN mt_TareaPotencial p ON p.tareaId = t.id "
            + "WHERE t.clienteRelacionado IS NULL AND LOWER(TRIM(t.clientePotencialNombre)) = LOWER(:nombre) AND t.id <> :excluida")
    List<Object[]> delMismoNombre(@Param("nombre") String nombre, @Param("excluida") Long excluida);
}
