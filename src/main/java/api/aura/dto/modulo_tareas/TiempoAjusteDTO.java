package api.aura.dto.modulo_tareas;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Peticiones (solo de administradores) y respuestas del ajuste manual del tiempo. */
public final class TiempoAjusteDTO {

    private TiempoAjusteDTO() {
    }

    /** Pasa {@code minutos} de una tarea a otra del mismo día. */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class RedistribuirRequest {
        private Integer usuarioId;
        private LocalDate fecha;
        private Long origenTareaId;
        private Long destinoTareaId;
        private Integer minutos;
        /** El tramo del que salen los minutos; sin él, salen de los más recientes del origen. */
        private Long tramoId;
        /** Con tramo: los minutos salen de su principio en vez de su final. */
        private boolean desdeInicio;
        private String motivo;
    }

    /** Añade tiempo a una tarea entre {@code inicio} y {@code fin}. */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class AnadirRequest {
        private Integer usuarioId;
        private Long tareaId;
        private LocalDateTime inicio;
        private LocalDateTime fin;
        private String motivo;
    }

    @Getter
    @AllArgsConstructor
    public static class Tramo {
        private final Long id;
        private final Long tareaId;
        private final String tareaTitulo;
        private final LocalDateTime inicio;
        /** Null si es el que está corriendo. */
        private final LocalDateTime fin;
        /** Segundos del tramo dentro del día consultado. */
        private final long segundos;
        private final String cierre;
        /** Añadido a mano: el único tipo que se puede quitar. */
        private final boolean anadido;
        /** Clasificación de la tarea (null si no la tiene): con ella la pantalla asigna el color de la línea del día. */
        private final String categoria;
        private final String subcategoria;
    }

    @Getter
    @AllArgsConstructor
    public static class Ajuste {
        private final Long id;
        private final String tipo;
        private final Integer autorId;
        private final String autorNombre;
        private final Long tareaOrigenId;
        private final String tareaOrigenTitulo;
        private final Long tareaDestinoId;
        private final String tareaDestinoTitulo;
        private final LocalDateTime inicio;
        private final LocalDateTime fin;
        private final long segundos;
        private final String motivo;
        private final LocalDateTime creadoEl;
    }

    /** Todo lo de un usuario en un día: sus tramos, el total por tarea y los ajustes registrados. */
    @Getter
    @AllArgsConstructor
    public static class Dia {
        private final Integer usuarioId;
        private final LocalDate fecha;
        private final long segundosTotales;
        private final List<Tramo> tramos;
        private final List<TiempoDTO.PorTarea> tareas;
        private final List<Ajuste> ajustes;
        /** Solo en un día sin tiempo: el anterior más cercano que sí lo tiene, o null si no hay ninguno. */
        private final LocalDate ultimoDiaConTiempo;
    }
}
