-- Ajustes del tiempo por tarea hechos por administradores (nivel 1): pasar minutos de una tarea a otra el mismo día o añadir
-- tiempo a una tarea. Es el registro de quién lo hizo, cuándo y por qué. El tiempo medido por el Workmeter nunca se borra:
-- solo se puede deshacer lo añadido a mano (tipo QUITAR_ANADIDO).
-- No toca modulotareas_tramos_tiempo. MariaDB 10.11. Se puede repetir sin riesgo.

CREATE TABLE IF NOT EXISTS modulotareas_tramos_ajustes (
    id                BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    usuario_id        INT          NOT NULL,
    autor_id          INT          NOT NULL,
    dia               DATE         NOT NULL,
    tipo              VARCHAR(20)  NOT NULL,
    tarea_origen_id   BIGINT       NULL,
    tarea_destino_id  BIGINT       NULL,
    inicio            DATETIME(3)  NULL,
    fin               DATETIME(3)  NULL,
    segundos          BIGINT       NOT NULL,
    motivo            VARCHAR(250) NULL,
    creado_el         DATETIME(3)  NOT NULL,
    KEY idx_ajuste_usuario_dia (usuario_id, dia),
    CONSTRAINT fk_ajuste_usuario FOREIGN KEY (usuario_id) REFERENCES usuarios (id),
    CONSTRAINT fk_ajuste_autor FOREIGN KEY (autor_id) REFERENCES usuarios (id),
    CONSTRAINT fk_ajuste_origen FOREIGN KEY (tarea_origen_id) REFERENCES modulotareas_tareas (id) ON DELETE SET NULL,
    CONSTRAINT fk_ajuste_destino FOREIGN KEY (tarea_destino_id) REFERENCES modulotareas_tareas (id) ON DELETE SET NULL
);

-- Comprobación
SELECT COUNT(*) AS ajustes FROM modulotareas_tramos_ajustes;
