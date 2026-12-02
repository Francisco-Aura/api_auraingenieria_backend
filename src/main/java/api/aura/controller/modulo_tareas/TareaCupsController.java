package api.aura.controller.modulo_tareas;

import api.aura.config.AuraUserHolder;
import api.aura.controller.SesionActual;
import api.aura.dto.modulo_tareas.TareaCupsDTO;
import api.aura.service.modulo_tareas.TareaCupsService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** CUPS trabajados en las tareas. La identidad es siempre la de la sesión. */
@RestController
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "workmeter.activo", havingValue = "true")
@RequestMapping("/api/tareas")
@RequiredArgsConstructor
public class TareaCupsController {

    private final TareaCupsService cupsService;

    @GetMapping("/{tareaId}/cups-trabajados")
    public List<TareaCupsDTO.Marca> listar(@PathVariable Long tareaId) {
        SesionActual.idRequerido();
        return cupsService.listar(tareaId);
    }

    /** Los CUPS del cliente de la tarea, para elegir los que se han mirado. */
    @GetMapping("/{tareaId}/cups-disponibles")
    public List<TareaCupsDTO.Disponible> disponibles(@PathVariable Long tareaId) {
        return cupsService.disponibles(tareaId, SesionActual.idRequerido());
    }

    @PostMapping("/{tareaId}/cups-trabajados")
    public List<TareaCupsDTO.Marca> marcar(@PathVariable Long tareaId, @RequestBody TareaCupsDTO.Peticion peticion) {
        return cupsService.marcar(tareaId, SesionActual.idRequerido(), AuraUserHolder.esAdmin(),
                peticion == null ? null : peticion.getCups());
    }

    @DeleteMapping("/{tareaId}/cups-trabajados/{marcaId}")
    public ResponseEntity<Void> quitar(@PathVariable Long tareaId, @PathVariable Long marcaId) {
        cupsService.quitar(tareaId, marcaId, SesionActual.idRequerido(), AuraUserHolder.esAdmin());
        return ResponseEntity.noContent().build();
    }

    /** Qué se ha hecho sobre un CUPS: tareas, personas y fechas. Un administrador ve lo de todos; el resto, lo suyo. */
    @GetMapping("/cups-trabajados/{cups}")
    public List<TareaCupsDTO.Historial> historial(@PathVariable String cups) {
        return cupsService.historial(cups, SesionActual.idRequerido(), AuraUserHolder.esAdmin());
    }
}
