-- Tareas de los proyectos del Planificador dentro de la gestión de tareas. Cada tarea de un proyecto tiene su copia en modulotareas_tareas
-- (la crea y la mantiene al día el backend): proyecto_id y proyecto_nombre dicen de qué proyecto es y tarea_proyecto_id cuál es su tarea
-- en el Planificador. El índice único de tarea_proyecto_id impide que haya dos copias de la misma tarea (los NULL no cuentan: las tareas
-- normales no lo llevan). Las columnas quedan vacías en las tareas que ya hay: no se toca ningún dato.
-- pl_tareas_proyecto.subcategoria: código de la subcategoría de Fotovoltaicas de cada paso (la fija la plantilla); vacío = la de su fase.
-- MariaDB 10.11. Lo aplica solo el backend al arrancar (una vez por entorno, queda anotado en pl_scripts); se puede repetir sin riesgo.

ALTER TABLE modulotareas_tareas
    ADD COLUMN IF NOT EXISTS proyecto_id VARCHAR(64) NULL,
    ADD COLUMN IF NOT EXISTS proyecto_nombre VARCHAR(255) NULL,
    ADD COLUMN IF NOT EXISTS tarea_proyecto_id VARCHAR(64) NULL;

ALTER TABLE modulotareas_tareas
    ADD INDEX IF NOT EXISTS idx_tarea_proyecto (proyecto_id);

ALTER TABLE modulotareas_tareas
    ADD UNIQUE INDEX IF NOT EXISTS uk_tarea_tarea_proyecto (tarea_proyecto_id);

ALTER TABLE pl_tareas_proyecto
    ADD COLUMN IF NOT EXISTS subcategoria VARCHAR(20) NOT NULL DEFAULT '';

-- Comprobación
SELECT COUNT(*) AS tareas FROM modulotareas_tareas;
