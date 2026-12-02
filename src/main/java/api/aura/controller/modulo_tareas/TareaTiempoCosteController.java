package api.aura.controller.modulo_tareas;

import api.aura.controller.SesionActual;
import api.aura.dto.modulo_tareas.CosteHoraDTO;
import api.aura.service.modulo_tareas.TareaTiempoCosteService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Coste por hora de los trabajadores, para la rentabilidad. Todo es solo para administradores (nivel 1). */
@RestController
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "workmeter.activo", havingValue = "true")
@RequestMapping("/api/tareas/tiempo/costes")
@RequiredArgsConstructor
public class TareaTiempoCosteController {

    private final TareaTiempoCosteService costeService;

    /** Todos los trabajadores con su coste de hoy y su histórico. */
    @GetMapping
    public List<CosteHoraDTO.Trabajador> listar() {
        SesionActual.exigirAdmin();
        return costeService.listar();
    }

    /** Fija el coste por hora de un trabajador desde una fecha. */
    @PostMapping
    public List<CosteHoraDTO.Trabajador> guardar(@RequestBody CosteHoraDTO.GuardarRequest r) {
        SesionActual.exigirAdmin();
        return costeService.guardar(SesionActual.idRequerido(), r.getUsuarioId(), r.getDesde(), r.getEurosHora());
    }

    @DeleteMapping("/{id}")
    public List<CosteHoraDTO.Trabajador> eliminar(@PathVariable Long id) {
        SesionActual.exigirAdmin();
        return costeService.eliminar(id);
    }
}
