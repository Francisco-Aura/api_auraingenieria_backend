package api.aura.controller.modulo_tareas;

import api.aura.config.AuraUserHolder;
import api.aura.controller.SesionActual;
import api.aura.dto.modulo_tareas.TiempoAjusteDTO;
import api.aura.dto.modulo_tareas.TiempoSolicitudDTO;
import api.aura.service.modulo_tareas.TareaTiempoSolicitudService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Solicitudes de cambio del tiempo por tarea. Pedir y retirar es de cada usuario sobre lo suyo (la identidad es la de la sesión);
 * aprobar y rechazar, solo de administradores (nivel 1).
 */
@RestController
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "workmeter.activo", havingValue = "true")
@RequestMapping("/api/tareas/tiempo/solicitudes")
@RequiredArgsConstructor
public class TareaTiempoSolicitudController {

    private final TareaTiempoSolicitudService solicitudService;

    /** Las de un usuario sobre un día. Las de otro, solo administradores. */
    @GetMapping
    public List<TiempoSolicitudDTO.Solicitud> delDia(
            @RequestParam Integer usuarioId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha) {
        SesionActual.exigirPropioOAdmin(usuarioId);
        return solicitudService.delDia(usuarioId, fecha);
    }

    /** Las que esperan respuesta: un administrador ve las de todos; el resto, las suyas. */
    @GetMapping("/pendientes")
    public List<TiempoSolicitudDTO.Solicitud> pendientes() {
        Integer actual = SesionActual.idRequerido();
        return solicitudService.pendientes(AuraUserHolder.esAdmin() ? null : actual);
    }

    /** El punto rojo del menú: cuántas esperan, si quien pregunta es quien recibe los avisos; si no, cero. */
    @GetMapping("/aviso")
    public Map<String, Long> aviso() {
        return Map.of("pendientes", solicitudService.pendientesDeAviso(SesionActual.idRequerido()));
    }

    @PostMapping
    public TiempoSolicitudDTO.Solicitud crear(@RequestBody TiempoSolicitudDTO.NuevaRequest r) {
        return solicitudService.crear(SesionActual.idRequerido(), r);
    }

    /** Aplica lo pedido y devuelve cómo queda ese día. */
    @PostMapping("/{id}/aprobar")
    public TiempoAjusteDTO.Dia aprobar(@PathVariable Long id) {
        SesionActual.exigirAdmin();
        return solicitudService.aprobar(SesionActual.idRequerido(), id);
    }

    @PostMapping("/{id}/rechazar")
    public TiempoSolicitudDTO.Solicitud rechazar(@PathVariable Long id,
                                                 @RequestBody(required = false) TiempoSolicitudDTO.RechazoRequest r) {
        SesionActual.exigirAdmin();
        return solicitudService.rechazar(SesionActual.idRequerido(), id, r == null ? null : r.getRespuesta());
    }

    /** Retirar una solicitud propia que sigue pendiente. */
    @DeleteMapping("/{id}")
    public void retirar(@PathVariable Long id) {
        solicitudService.retirar(SesionActual.idRequerido(), id);
    }
}
