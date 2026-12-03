-- Coste por hora de cada trabajador, con histórico: cada fila vale desde su fecha hasta que otra posterior la sustituya.
-- Lo usa la rentabilidad por cliente (tiempo de cronómetro x coste vigente ese día). Solo lo gestionan administradores (nivel 1).
-- MariaDB 10.11. Se puede repetir sin riesgo.

CREATE TABLE IF NOT EXISTS modulotareas_coste_hora (
    id          BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    usuario_id  INT           NOT NULL,
    desde       DATE          NOT NULL,
    euros_hora  DECIMAL(8,2)  NOT NULL,
    autor_id    INT           NOT NULL,
    creado_el   DATETIME(3)   NOT NULL,
    UNIQUE KEY uq_coste_usuario_desde (usuario_id, desde),
    CONSTRAINT fk_coste_usuario FOREIGN KEY (usuario_id) REFERENCES usuarios (id),
    CONSTRAINT fk_coste_autor FOREIGN KEY (autor_id) REFERENCES usuarios (id)
);

-- Comprobación
SELECT COUNT(*) AS costes FROM modulotareas_coste_hora;
