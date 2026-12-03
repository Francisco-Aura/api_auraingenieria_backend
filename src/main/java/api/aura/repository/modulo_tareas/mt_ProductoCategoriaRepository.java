package api.aura.repository.modulo_tareas;

import api.aura.entity.modulo_tareas.mt_ProductoCategoria;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface mt_ProductoCategoriaRepository extends JpaRepository<mt_ProductoCategoria, mt_ProductoCategoria.Clave> {

    /**
     * Pares [cliente, categoría] que piden tareas repetitivas: clientes de alta con un servicio que no ha terminado ni se ha dado de baja
     * (NULL, año 1 y año 1900 significan «sin baja») y cuyo producto abre esa categoría.
     */
    @Query("""
            SELECT DISTINCT s.cliente.id, p.categoriaId FROM Servicio s, mt_ProductoCategoria p
            WHERE p.productoId = s.idProducto
              AND (s.fechaFinServicio IS NULL OR s.fechaFinServicio >= CURRENT_DATE)
              AND (s.fechaBaja IS NULL OR YEAR(s.fechaBaja) = 1 OR YEAR(s.fechaBaja) = 1900)
              AND (s.cliente.fechaBaja IS NULL OR YEAR(s.cliente.fechaBaja) = 1 OR YEAR(s.cliente.fechaBaja) = 1900)
            """)
    List<Object[]> clientesConServicio();
}
