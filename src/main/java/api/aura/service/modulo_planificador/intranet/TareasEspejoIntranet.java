package api.aura.service.modulo_planificador.intranet;

import api.aura.config.UsuarioPlanificadorHolder;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_planificador.pl_Presupuesto;
import api.aura.entity.modulo_planificador.pl_Propuesta;
import api.aura.entity.modulo_planificador.pl_Proyecto;
import api.aura.entity.modulo_planificador.pl_ProyectoComercial;
import api.aura.entity.modulo_planificador.pl_TareaProyecto;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_planificador.pl_PresupuestoRepository;
import api.aura.repository.modulo_planificador.pl_PropuestaRepository;
import api.aura.repository.modulo_planificador.pl_ProyectoComercialRepository;
import api.aura.repository.modulo_planificador.pl_ProyectoRepository;
import api.aura.repository.modulo_planificador.pl_TareaProyectoRepository;
import api.aura.service.modulo_planificador.AvisosService;
import api.aura.service.modulo_planificador.TareasEspejoPort;
import api.aura.service.modulo_planificador.intranet.EspejoMapeo.ClienteProyecto;
import api.aura.service.modulo_tareas.TareaEspejoService;
import api.aura.service.modulo_tareas.TareaEspejoService.Datos;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Las tareas de los proyectos del Planificador como tareas de la gestión de tareas de la intranet. Aquí se lee el proyecto (sus
 * tareas, su cliente y quién hace cada una) y se le pasa a {@link TareaEspejoService}, que escribe las copias.
 *
 * <p>Quién hace cada tarea: el Planificador reparte por departamento (grupo de trabajo), no por persona. Si el departamento
 * tiene UNA sola persona se le asigna; si tiene varias o ninguna, queda sin asignar para que alguien la coja o se la den.
 * Va en su propia transacción: se llama después de guardar el proyecto y lo guardado no se deshace si esto falla.
 */
@Component
@RequiredArgsConstructor
public class TareasEspejoIntranet implements TareasEspejoPort {

    private final pl_ProyectoRepository proyectos;
    private final pl_TareaProyectoRepository tareas;
    private final pl_PropuestaRepository propuestas;
    private final pl_PresupuestoRepository presupuestos;
    private final pl_ProyectoComercialRepository comerciales;
    private final UsuarioRepository usuarios;
    private final TareaEspejoService espejo;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void sincronizar(String proyectoId) {
        pl_Proyecto proyecto = proyectos.findById(proyectoId).filter(p -> p.getEliminadoEl() == null).orElse(null);
        if (proyecto == null) {
            espejo.sincronizar(proyectoId, null, List.of());
            return;
        }
        ClienteProyecto cliente = cliente(proyecto);
        Integer creador = creador();
        Map<String, List<Integer>> usuariosPorGrupo = new HashMap<>();
        List<Datos> datos = new ArrayList<>();
        for (pl_TareaProyecto t : tareas.findByProyectoId(proyectoId).stream()
                .sorted(Comparator.comparingInt(pl_TareaProyecto::getPosicion)).toList()) {
            datos.add(EspejoMapeo.datos(proyecto, t, cliente, asignado(t.getDepartamento(), usuariosPorGrupo), creador));
        }
        espejo.sincronizar(proyectoId, proyecto.getNombre(), datos);
    }

    /** El único usuario de los grupos del departamento; si hay varios o ninguno, nadie. */
    private Integer asignado(String departamento, Map<String, List<Integer>> usuariosPorGrupo) {
        Map<Integer, Boolean> distintos = new LinkedHashMap<>();
        for (String grupo : AvisosService.gruposDe(departamento)) {
            usuariosPorGrupo.computeIfAbsent(grupo, g -> usuarios.findByGrupo(g).stream().map(Usuario::getId).toList())
                    .forEach(id -> distintos.put(id, true));
        }
        return distintos.size() == 1 ? distintos.keySet().iterator().next() : null;
    }

    /** Quien hace la petición (el usuario que manda el front); sin identificar, nadie. */
    private static Integer creador() {
        UsuarioPlanificadorHolder.Usuario u = UsuarioPlanificadorHolder.get();
        return u == null ? null : u.id();
    }

    /**
     * El cliente del proyecto: el de la propuesta de la que viene (cliente de la intranet, o su nombre si es potencial); sin propuesta,
     * la empresa del contrato como nombre. Si no se sabe, ninguno.
     */
    private ClienteProyecto cliente(pl_Proyecto proyecto) {
        Integer id = null;
        String nombre = null;
        String propuestaId = proyecto.getPropuestaId();
        if (propuestaId != null && !propuestaId.isBlank()) {
            pl_Propuesta propuesta = propuestas.findById(propuestaId).orElse(null);
            pl_Presupuesto presupuesto = propuesta == null ? null : presupuestos.findById(propuesta.getPresupuestoId()).orElse(null);
            if (presupuesto != null) {
                id = presupuesto.getClienteId();
                String comercialId = presupuesto.getProyectoId();
                if (comercialId != null && !comercialId.isBlank()) {
                    nombre = comerciales.findById(comercialId).map(pl_ProyectoComercial::getClienteNombre).filter(n -> !n.isBlank()).orElse(null);
                }
            }
        }
        if (nombre == null && proyecto.getPartesContrato().get("empresa") != null) {
            nombre = String.valueOf(proyecto.getPartesContrato().get("empresa")).strip();
        }
        return id == null && (nombre == null || nombre.isBlank()) ? ClienteProyecto.NINGUNO : new ClienteProyecto(id, nombre);
    }
}
