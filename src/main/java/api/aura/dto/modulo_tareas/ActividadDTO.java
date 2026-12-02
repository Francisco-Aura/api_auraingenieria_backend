package api.aura.dto.modulo_tareas;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.List;

/** Actividades (trabajo persistente: llamadas, incidencias...) que se pueden arrancar sin crear una tarea a mano. */
public final class ActividadDTO {

    private ActividadDTO() {
    }

    /** Una actividad: una subcategoría persistente dentro de una categoría. */
    @Getter
    @AllArgsConstructor
    public static class Actividad {
        private final Long subcategoriaId;
        private final String nombre;
        private final String codigo;
    }

    @Getter
    @AllArgsConstructor
    public static class PorCategoria {
        private final Long categoriaId;
        private final String nombre;
        private final String codigo;
        private final List<Actividad> actividades;
    }
}
