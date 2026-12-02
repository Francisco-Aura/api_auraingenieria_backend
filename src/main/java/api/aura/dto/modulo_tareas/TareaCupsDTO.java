package api.aura.dto.modulo_tareas;

import java.time.LocalDate;
import java.util.List;

/** CUPS trabajados en las tareas: qué puntos de suministro se han mirado, sin medir tiempo. */
public final class TareaCupsDTO {

    private TareaCupsDTO() {
    }

    /** Un CUPS marcado en una tarea. */
    public record Marca(Long id, String cups, Integer usuarioId, String usuarioNombre, LocalDate fecha) {
    }

    /** Un CUPS del cliente de la tarea, para elegirlo. */
    public record Disponible(String cups, String tipo, String direccion, boolean marcadoHoy) {
    }

    /** Trabajo hecho sobre un CUPS: en qué tarea, quién y cuándo. */
    public record Historial(Long id, Long tareaId, String tareaTitulo, String clienteNombre, String subcategoriaNombre,
                            Integer usuarioId, String usuarioNombre, LocalDate fecha) {
    }

    /** Cuerpo para marcar varios CUPS de una vez. */
    public static class Peticion {
        private List<String> cups;

        public List<String> getCups() {
            return cups;
        }

        public void setCups(List<String> cups) {
            this.cups = cups;
        }
    }
}
