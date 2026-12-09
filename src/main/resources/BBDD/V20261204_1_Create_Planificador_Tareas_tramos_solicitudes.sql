-- Solicitudes de cambio del tiempo por tarea: el usuario pide un cambio concreto sobre su tiempo (pasar minutos de una tarea a
-- otra, añadir un periodo o quitar uno añadido a mano) y un administrador (nivel 1) lo aprueba o lo rechaza. Aprobar aplica el
-- ajuste, que queda además en modulotareas_tramos_ajustes.
-- No toca modulotareas_tramos_tiempo. MariaDB 10.11. Se puede repetir sin riesgo.

CREATE TABLE IF NOT EXISTS modulotareas_tramos_solicitudes (
    id                BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    usuario_id        INT          NOT NULL,
    dia               DATE         NOT NULL,
    tipo              VARCHAR(20)  NOT NULL,
    tarea_origen_id   BIGINT       NULL,
    tarea_destino_id  BIGINT       NULL,
    tramo_id          BIGINT       NULL,
    inicio            DATETIME(3)  NULL,
    fin               DATETIME(3)  NULL,
    segundos          BIGINT       NOT NULL,
    motivo            VARCHAR(250) NULL,
    estado            VARCHAR(12)  NOT NULL,
    creada_el         DATETIME(3)  NOT NULL,
    resuelta_por      INT          NULL,
    resuelta_el       DATETIME(3)  NULL,
    respuesta         VARCHAR(250) NULL,
    KEY idx_solicitud_usuario_dia (usuario_id, dia),
    KEY idx_solicitud_estado (estado),
    CONSTRAINT fk_solicitud_usuario FOREIGN KEY (usuario_id) REFERENCES usuarios (id),
    CONSTRAINT fk_solicitud_resuelta_por FOREIGN KEY (resuelta_por) REFERENCES usuarios (id),
    CONSTRAINT fk_solicitud_origen FOREIGN KEY (tarea_origen_id) REFERENCES modulotareas_tareas (id) ON DELETE SET NULL,
    CONSTRAINT fk_solicitud_destino FOREIGN KEY (tarea_destino_id) REFERENCES modulotareas_tareas (id) ON DELETE SET NULL
);

-- Comprobación
SELECT COUNT(*) AS solicitudes FROM modulotareas_tramos_solicitudes;
