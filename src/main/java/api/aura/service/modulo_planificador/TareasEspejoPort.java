package api.aura.service.modulo_planificador;

/**
 * Salida del Planificador hacia la gestión de tareas de la intranet: cada tarea de un proyecto tiene allí su copia. Al integrar el
 * módulo en el monolito se implementa con los servicios de modulo_tareas; las pruebas del Planificador suelto no tienen conexión.
 */
public interface TareasEspejoPort {

    /**
     * Deja las tareas del proyecto en la gestión de tareas como están en el Planificador: crea las que faltan, actualiza las que
     * cambiaron y retira las de tareas que ya no existen (o todas, si el proyecto se eliminó). Se puede repetir sin efecto.
     */
    void sincronizar(String proyectoId);
}
