-- Tipo de trabajo de cada subcategoría de tareas DENTRO DE CADA CATEGORÍA y CUPS trabajados en cada tarea.
-- La clasificación sale del Excel «Tareas - Subcategorías» (columna tipo):
--   · GENERAL: trabajo repetitivo que siempre ocurre (llamadas, revisión de facturas, edición de vídeo...). No se crea una tarea cada vez:
--     hay una tarea por cliente, categoría y subcategoría (la compartida que abre su servicio, o la propia de cada persona si no la
--     tiene), que no se completa y a la que se imputa tiempo.
--   · EVENTUAL: trabajo específico, con principio y fin. Es una tarea normal. Es lo que no aparece en la tabla.
-- Una misma subcategoría puede ser distinta según la categoría (Incidencias es eventual en Gestión Energética y general en Telemedida).
-- Tablas propias del Workmeter: no tocan modulotareas_categorias, modulotareas_subcategorias ni modulotareas_tareas.
-- MariaDB 10.11. Lo aplica solo el backend al arrancar; se puede repetir sin riesgo.

-- Primera versión de esta clasificación (por subcategoría sola, sin categoría), sustituida por la de abajo
DROP TABLE IF EXISTS modulotareas_subcategoria_tipo;

CREATE TABLE IF NOT EXISTS modulotareas_tipo_trabajo (
    categoria_id    BIGINT      NOT NULL,
    subcategoria_id BIGINT      NOT NULL,
    tipo            VARCHAR(10) NOT NULL,
    PRIMARY KEY (categoria_id, subcategoria_id),
    CONSTRAINT fk_tipo_trabajo_cat FOREIGN KEY (categoria_id) REFERENCES modulotareas_categorias (id) ON DELETE CASCADE,
    CONSTRAINT fk_tipo_trabajo_sub FOREIGN KEY (subcategoria_id) REFERENCES modulotareas_subcategorias (id) ON DELETE CASCADE
);

-- Qué parejas categoría-subcategoría son GENERALES lo anota el backend en cada arranque con el Workmeter activo
-- (TareaClasificacionService).

-- CUPS que se han mirado trabajando en una tarea: constancia de qué se hizo, sin medir tiempo por CUPS.
-- Un mismo CUPS en la misma tarea, por la misma persona y el mismo día cuenta una sola vez.
CREATE TABLE IF NOT EXISTS modulotareas_tarea_cups (
    id          BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    tarea_id    BIGINT       NOT NULL,
    cups        VARCHAR(100) NOT NULL,
    usuario_id  INT          NOT NULL,
    fecha       DATE         NOT NULL,
    creado_el   DATETIME(3)  NOT NULL,
    UNIQUE KEY uq_tarea_cups_dia (tarea_id, cups, usuario_id, fecha),
    KEY idx_tarea_cups_cups (cups),
    CONSTRAINT fk_tarea_cups_tarea FOREIGN KEY (tarea_id) REFERENCES modulotareas_tareas (id) ON DELETE CASCADE,
    CONSTRAINT fk_tarea_cups_usuario FOREIGN KEY (usuario_id) REFERENCES usuarios (id)
);

-- Comprobación
SELECT COUNT(*) AS parejas_clasificadas FROM modulotareas_tipo_trabajo;
SELECT COUNT(*) AS cups_trabajados FROM modulotareas_tarea_cups;
