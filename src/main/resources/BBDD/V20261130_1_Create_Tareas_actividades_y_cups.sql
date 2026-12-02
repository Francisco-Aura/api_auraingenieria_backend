-- Tipo de trabajo de cada subcategoría de tareas DENTRO DE CADA CATEGORÍA y CUPS trabajados en cada tarea.
-- La clasificación sale del Excel «Tareas - Subcategorías» (columna tipo):
--   · GENERAL: trabajo repetitivo que siempre ocurre (llamadas, revisión de facturas, edición de vídeo...). No se crea una tarea cada vez:
--     cada persona tiene una tarea «actividad» por categoría, subcategoría y cliente, que se crea sola la primera vez que se usa, no se
--     completa y a la que se imputa tiempo.
--   · EVENTUAL: trabajo específico, con principio y fin. Es una tarea normal. Es lo que no aparece en la tabla.
-- Una misma subcategoría puede ser distinta según la categoría (Incidencias es eventual en Gestión Energética y general en Telemedida).
-- Tablas propias del Workmeter: no tocan modulotareas_categorias, modulotareas_subcategorias ni modulotareas_tareas.
-- MariaDB 10.11. Se aplica a mano; se puede repetir sin riesgo.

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

-- Las parejas categoría-subcategoría GENERALES. La categoría va por su código (GE, FV, TM, GEN) o, si no tiene uno conocido, por su nombre;
-- la subcategoría, por su código. Solo se anota una pareja si existe en la base (en cada entorno pueden faltar subcategorías o categorías).
INSERT IGNORE INTO modulotareas_tipo_trabajo (categoria_id, subcategoria_id, tipo)
SELECT c.id, s.id, 'GENERAL'
FROM (
    -- Generales
    SELECT 'GEN' AS cat, 'ADM_GEN' AS sub UNION ALL SELECT 'GEN', 'BANCOS' UNION ALL SELECT 'GEN', 'FAC_PROV'
    UNION ALL SELECT 'GEN', 'FAC_CLI' UNION ALL SELECT 'GEN', 'SERV_LIQ' UNION ALL SELECT 'GEN', 'TRAB_EMP'
    UNION ALL SELECT 'GEN', 'REUNION' UNION ALL SELECT 'GEN', 'FORM'
    -- Gestión Energética
    UNION ALL SELECT 'GE', 'EST_COM' UNION ALL SELECT 'GE', 'SWITCH' UNION ALL SELECT 'GE', 'EST_POT'
    UNION ALL SELECT 'GE', 'REV_FAC' UNION ALL SELECT 'GE', 'REV_INF' UNION ALL SELECT 'GE', 'REV_ALM'
    UNION ALL SELECT 'GE', 'LLAM' UNION ALL SELECT 'GE', 'TAR_VAR' UNION ALL SELECT 'GE', 'FACT'
    -- Telemedida
    UNION ALL SELECT 'TM', 'CONF_PLAT' UNION ALL SELECT 'TM', 'INCID' UNION ALL SELECT 'TM', 'LLAM'
    UNION ALL SELECT 'TM', 'TAR_VAR' UNION ALL SELECT 'TM', 'FACT'
    -- Marketing
    UNION ALL SELECT 'Marketing', 'ANA_DAT' UNION ALL SELECT 'Marketing', 'EDI_POST' UNION ALL SELECT 'Marketing', 'EDI_TRA'
    UNION ALL SELECT 'Marketing', 'EDI_VID' UNION ALL SELECT 'Marketing', 'EMA_MKT' UNION ALL SELECT 'Marketing', 'GRA_MKT'
    UNION ALL SELECT 'Marketing', 'GUI_AUR' UNION ALL SELECT 'Marketing', 'GUI_PER' UNION ALL SELECT 'Marketing', 'SEO_BLOG'
    UNION ALL SELECT 'Marketing', 'SEO_OT' UNION ALL SELECT 'Marketing', 'SEO_PG' UNION ALL SELECT 'Marketing', 'SEO_TR'
    UNION ALL SELECT 'Marketing', 'PRO_MKT' UNION ALL SELECT 'Marketing', 'PLA_MKT' UNION ALL SELECT 'Marketing', 'OVP_MKT'
) g
JOIN modulotareas_categorias c ON c.codigo = g.cat OR c.nombre = g.cat
JOIN modulotareas_subcategorias s ON s.codigo = g.sub
JOIN modulotareas_categorias_subcategorias cs ON cs.categoria_id = c.id AND cs.subcategoria_id = s.id;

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
SELECT c.nombre AS categoria, s.nombre AS subcategoria, t.tipo
FROM modulotareas_tipo_trabajo t
JOIN modulotareas_categorias c ON c.id = t.categoria_id
JOIN modulotareas_subcategorias s ON s.id = t.subcategoria_id
ORDER BY c.nombre, s.nombre;
SELECT COUNT(*) AS cups_trabajados FROM modulotareas_tarea_cups;
