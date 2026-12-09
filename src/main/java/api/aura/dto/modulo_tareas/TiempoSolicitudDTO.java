package api.aura.dto.modulo_tareas;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Peticiones y respuestas de las solicitudes de cambio del tiempo. */
public final class TiempoSolicitudDTO {

    private TiempoSolicitudDTO() {
    }

    /**
     * Lo que se pide, según el tipo: REDISTRIBUIR (fecha, tareas de origen y destino, minutos), ANADIR (tarea de destino, inicio,
     * fin) o QUITAR_ANADIDO (tramoId). No lleva usuario: siempre es el de la sesión.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class NuevaRequest {
        private String tipo;
        private LocalDate fecha;
        private Long origenTareaId;
        private Long destinoTareaId;
        private Integer minutos;
        private LocalDateTime inicio;
        private LocalDateTime fin;
        /** En QUITAR_ANADIDO, el tiempo a quitar; en REDISTRIBUIR (opcional), el tramo del que salen los minutos. */
        private Long tramoId;
        /** En REDISTRIBUIR con tramo: los minutos salen de su principio en vez de su final. */
        private boolean desdeInicio;
        private String motivo;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    public static class RechazoRequest {
        private String respuesta;
    }

    @Getter
    @AllArgsConstructor
    public static class Solicitud {
        private final Long id;
        private final Integer usuarioId;
        private final String usuarioNombre;
        private final LocalDate dia;
        private final String tipo;
        private final Long tareaOrigenId;
        private final String tareaOrigenTitulo;
        private final Long tareaDestinoId;
        private final String tareaDestinoTitulo;
        private final Long tramoId;
        private final boolean desdeInicio;
        private final LocalDateTime inicio;
        private final LocalDateTime fin;
        private final long segundos;
        private final String motivo;
        private final String estado;
        private final LocalDateTime creadaEl;
        private final String resueltaPorNombre;
        private final LocalDateTime resueltaEl;
        private final String respuesta;
    }
}
