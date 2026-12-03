-- CIF de los clientes potenciales de las tareas (Workmeter). El nombre de un potencial es texto libre y se escribe de muchas formas,
-- el CIF es lo que lo identifica y con lo que se juntan sus tiempos.
-- Tabla propia del Workmeter: no toca modulotareas_tareas. Si la tarea se elimina, su fila se va con ella.
-- MariaDB 10.11. Lo aplica solo el backend al arrancar; se puede repetir sin riesgo.

CREATE TABLE IF NOT EXISTS modulotareas_tarea_potencial (
    tarea_id BIGINT      NOT NULL PRIMARY KEY,
    cif      VARCHAR(20) NOT NULL,
    KEY idx_tarea_potencial_cif (cif),
    CONSTRAINT fk_tarea_potencial_tarea FOREIGN KEY (tarea_id) REFERENCES modulotareas_tareas (id) ON DELETE CASCADE
);

-- Comprobación
SELECT COUNT(*) AS potenciales_con_cif FROM modulotareas_tarea_potencial;
