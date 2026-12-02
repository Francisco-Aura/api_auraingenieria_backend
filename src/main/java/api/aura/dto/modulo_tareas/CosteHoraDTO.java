package api.aura.dto.modulo_tareas;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Peticiones y respuestas del coste por hora de los trabajadores (solo administradores). */
public final class CosteHoraDTO {

    private CosteHoraDTO() {
    }

    /** Fija el coste por hora de un trabajador desde una fecha. Si ya había uno para esa fecha, lo sustituye. */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class GuardarRequest {
        private Integer usuarioId;
        private LocalDate desde;
        private BigDecimal eurosHora;
    }

    @Getter
    @AllArgsConstructor
    public static class Tramo {
        private final Long id;
        private final LocalDate desde;
        private final BigDecimal eurosHora;
        private final String autorNombre;
    }

    /** Un trabajador con su coste de hoy (si tiene) y su histórico, del más reciente al más antiguo. */
    @Getter
    @AllArgsConstructor
    public static class Trabajador {
        private final Integer usuarioId;
        private final String nombre;
        private final BigDecimal costeActual;
        private final List<Tramo> historial;
    }
}
