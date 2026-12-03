-- Tareas repetitivas por los servicios contratados de cada cliente.
-- Aquí solo van las tablas. Los datos y las tareas los crea el backend con el Workmeter activo (workmeter.activo=true):
-- al arrancar, tras estos scripts, y las tareas además cada minuto para los servicios que se contraten después.
-- Con el Workmeter apagado las tablas se quedan sin uso y no se crea ninguna tarea.
-- Tablas propias del Workmeter: no tocan las de tareas, clientes ni productos. MariaDB 10.11. Lo aplica solo el backend al
-- arrancar; se puede repetir sin riesgo.

CREATE TABLE IF NOT EXISTS modulotareas_producto_categoria (
    producto_id  INT    NOT NULL,
    categoria_id BIGINT NOT NULL,
    PRIMARY KEY (producto_id, categoria_id),
    CONSTRAINT fk_producto_categoria_cat FOREIGN KEY (categoria_id) REFERENCES modulotareas_categorias (id) ON DELETE CASCADE
);

-- Una fila por tarea repetitiva ya creada. Si la tarea (o el cliente) se elimina, la fila se va con ella
CREATE TABLE IF NOT EXISTS modulotareas_tarea_repetitiva (
    cliente_id      INT    NOT NULL,
    categoria_id    BIGINT NOT NULL,
    subcategoria_id BIGINT NOT NULL,
    tarea_id        BIGINT NOT NULL,
    PRIMARY KEY (cliente_id, categoria_id, subcategoria_id),
    CONSTRAINT fk_tarea_repetitiva_tarea FOREIGN KEY (tarea_id) REFERENCES modulotareas_tareas (id) ON DELETE CASCADE
);

-- Qué categoría abre cada producto lo anota el backend en cada arranque con el Workmeter activo (TareaClasificacionService).
