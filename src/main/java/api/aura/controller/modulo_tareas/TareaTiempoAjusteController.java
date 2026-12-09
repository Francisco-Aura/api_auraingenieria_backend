package api.aura.controller.modulo_tareas;

import api.aura.controller.SesionActual;
import api.aura.dto.modulo_tareas.TiempoAjusteDTO;
import api.aura.service.modulo_tareas.TareaTiempoAjusteService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

/**
 * Ajuste manual del tiempo por tarea. Cambiarlo es solo de administradores (nivel 1); cada usuario puede ver su propio día y pedir
 * cambios ({@link TareaTiempoSolicitudController}). No hay ninguna operación que borre tiempo medido: solo se puede quitar lo
 * añadido a mano.
 */
@RestController
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "workmeter.activo", havingValue = "true")
@RequestMapping("/api/tareas/tiempo/ajustes")
@RequiredArgsConstructor
public class TareaTiempoAjusteController {

    private final TareaTiempoAjusteService ajusteService;

    /** Tramos de un usuario en un día, total por tarea y ajustes ya registrados. Los de otro, solo administradores. */
    @GetMapping("/dia")
    public TiempoAjusteDTO.Dia dia(
            @RequestParam Integer usuarioId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha) {
        SesionActual.exigirPropioOAdmin(usuarioId);
        return ajusteService.dia(usuarioId, fecha);
    }

    /** Pasa minutos de una tarea a otra del mismo día. El total del usuario no cambia. */
    @PostMapping("/redistribuir")
    public TiempoAjusteDTO.Dia redistribuir(@RequestBody TiempoAjusteDTO.RedistribuirRequest r) {
        SesionActual.exigirAdmin();
        return ajusteService.redistribuir(SesionActual.idRequerido(), r.getUsuarioId(), r.getFecha(), r.getOrigenTareaId(),
                r.getDestinoTareaId(), r.getMinutos(), r.getMotivo(), r.getTramoId(), r.isDesdeInicio());
    }

    /** Añade tiempo a una tarea; no puede solaparse con el que el usuario ya tiene. */
    @PostMapping("/anadir")
    public TiempoAjusteDTO.Dia anadir(@RequestBody TiempoAjusteDTO.AnadirRequest r) {
        SesionActual.exigirAdmin();
        return ajusteService.anadir(SesionActual.idRequerido(), r.getUsuarioId(), r.getTareaId(), r.getInicio(), r.getFin(),
                r.getMotivo());
    }

    /** Deshace un tiempo añadido a mano. Con tiempo medido responde con error. */
    @DeleteMapping("/anadidos/{tramoId}")
    public TiempoAjusteDTO.Dia quitarAnadido(@PathVariable Long tramoId) {
        SesionActual.exigirAdmin();
        return ajusteService.quitarAnadido(SesionActual.idRequerido(), tramoId);
    }
}
