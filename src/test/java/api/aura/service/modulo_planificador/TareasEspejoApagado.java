package api.aura.service.modulo_planificador;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Solo para las pruebas: sin conexión con la gestión de tareas de la intranet (en la aplicación real lo hace TareasEspejoIntranet). */
// Solo con el perfil de las pruebas del Planificador: en las pruebas que arrancan la intranet entera
// ya está el de verdad (TareasEspejoIntranet) y con los dos Spring no sabría cuál usar.
@Component
@Profile("planificador")
class TareasEspejoApagado implements TareasEspejoPort {

    @Override
    public void sincronizar(String proyectoId) {
        // nada
    }
}
