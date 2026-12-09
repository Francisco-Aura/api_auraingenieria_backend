-- Solicitudes de pasar minutos de un tramo: de qué extremo salen. Vacío o 0, del final (como hasta ahora); 1, del principio.
-- MariaDB 10.11. Se puede repetir sin riesgo.

ALTER TABLE modulotareas_tramos_solicitudes ADD COLUMN IF NOT EXISTS desde_inicio TINYINT(1) NULL AFTER tramo_id;
