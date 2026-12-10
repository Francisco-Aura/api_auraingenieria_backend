package api.aura.controller.modulo_tareas;

import api.aura.controller.SesionActual;
import api.aura.dto.modulo_tareas.TiempoDTO;
import api.aura.service.modulo_tareas.TareaTiempoService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

/** Control de tiempo por tarea. La identidad es siempre la de la sesión: nadie controla el tiempo de otro. */
@RestController
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "workmeter.activo", havingValue = "true")
@RequestMapping("/api/tareas/tiempo")
@RequiredArgsConstructor
public class TareaTiempoController {

    private final TareaTiempoService tiempoService;
    private final api.aura.service.modulo_tareas.TareaService tareaService;
    private final api.aura.service.modulo_tareas.TareaTiempoAnalisisService analisisService;
    private final api.aura.service.modulo_tareas.TareaTiempoPresupuestoService presupuestoService;
    private final api.aura.service.modulo_tareas.TareaActividadService actividadService;
    private final api.aura.service.modulo_tareas.TareaLlamadaService llamadaService;
    private final api.aura.service.modulo_tareas.TareaRepartoClientesService repartoService;

    /** «Varios clientes»: lo de hoy en esa tarea que aún no es de ningún cliente. */
    @GetMapping("/reparto/{tareaId}")
    public TiempoDTO.PorRepartir porRepartir(@PathVariable Long tareaId) {
        return new TiempoDTO.PorRepartir(repartoService.pendiente(SesionActual.idRequerido(), tareaId));
    }

    /** Reparte ese tiempo entre los clientes marcados, en proporción a sus minutos. */
    @PostMapping("/reparto/{tareaId}")
    public TiempoDTO.Estado repartir(@PathVariable Long tareaId,
                                     @org.springframework.web.bind.annotation.RequestBody java.util.List<TiempoDTO.ParteCliente> partes) {
        return repartoService.repartir(SesionActual.idRequerido(), tareaId, partes);
    }

    @PostMapping("/iniciar/{tareaId}")
    public TiempoDTO.Estado iniciar(@PathVariable Long tareaId,
                                    @RequestParam(required = false) java.time.Instant instante) {
        return tiempoService.iniciar(tareaId, SesionActual.idRequerido(), instante);
    }

    @PostMapping("/pausar")
    public TiempoDTO.Estado pausar(@RequestParam(required = false, defaultValue = "0") long inactivoSegundos,
                                   @RequestParam(required = false) java.time.Instant instante) {
        return tiempoService.pausar(SesionActual.idRequerido(), inactivoSegundos, instante);
    }

    /**
     * Al volver de una inactividad: TRABAJANDO (suma el tiempo), BANO (no) o LLAMADA (suma, pero a otra tarea: {@code tareaId}
     * existente o {@code titulo} para crear una nueva).
     */
    @PostMapping("/inactividad")
    public TiempoDTO.Estado resolverInactividad(@RequestParam String motivo,
                                                @RequestParam(required = false) Long tareaId,
                                                @RequestParam(required = false) String titulo) {
        return tiempoService.resolverInactividad(SesionActual.idRequerido(), motivo, tareaId, titulo);
    }

    @PostMapping("/reanudar")
    public TiempoDTO.Estado reanudar() {
        return tiempoService.reanudar(SesionActual.idRequerido());
    }

    /** Vuelve a lo que se hacía antes de la tarea de ahora, saltándose las actividades (tras una llamada). */
    @PostMapping("/volver")
    public TiempoDTO.Estado volver() {
        return tiempoService.volver(SesionActual.idRequerido());
    }

    /** El botón de teléfono: pausa lo que se hacía y empieza una llamada. */
    @PostMapping("/llamada/iniciar")
    public TiempoDTO.Estado iniciarLlamada(@RequestParam(required = false) java.time.Instant instante) {
        return llamadaService.iniciar(SesionActual.idRequerido(), instante);
    }

    /** De qué cliente era la última llamada, ya colgada (sin cliente si no se indica): todo su tiempo pasa a las llamadas de ese cliente. */
    @PostMapping("/llamada/cliente")
    public TiempoDTO.Estado clienteDeLaLlamada(@RequestParam(required = false) Integer clienteId) {
        return llamadaService.clienteDeLaUltima(SesionActual.idRequerido(), clienteId);
    }

    /** Registra una llamada que ya pasó: de {@code inicio} a {@code fin} (y el cliente, si se indica) pasan a las llamadas. */
    @PostMapping("/llamada/registrar")
    public TiempoDTO.Estado registrarLlamada(@RequestParam java.time.Instant inicio, @RequestParam java.time.Instant fin,
                                             @RequestParam(required = false) Integer clienteId) {
        return llamadaService.registrar(SesionActual.idRequerido(), inicio, fin, clienteId);
    }

    /** Cuelga: vuelve a la tarea que se hacía antes de la llamada. */
    @PostMapping("/llamada/colgar")
    public TiempoDTO.Estado colgarLlamada(@RequestParam(required = false) java.time.Instant instante) {
        return llamadaService.colgar(SesionActual.idRequerido(), instante);
    }

    /** La tarea de llamadas del usuario para un cliente (o sin cliente), sin arrancar el cronómetro: sirve para asignarle una inactividad. */
    @PostMapping("/llamada/tarea")
    public api.aura.dto.modulo_tareas.TareaDTO tareaDeLlamada(@RequestParam(required = false) Integer clienteId) {
        return llamadaService.tareaDeLlamada(SesionActual.idRequerido(), clienteId);
    }

    /** Actividades que se pueden arrancar, por categoría. */
    @GetMapping("/actividades")
    public java.util.List<api.aura.dto.modulo_tareas.ActividadDTO.PorCategoria> actividades() {
        SesionActual.idRequerido();
        return actividadService.catalogo();
    }

    /**
     * La tarea del usuario de la sesión para una actividad y un cliente (sin cliente si no se indica): la que ya tiene o una nueva, sin
     * arrancar el cronómetro.
     */
    @PostMapping("/actividades/tarea")
    public api.aura.dto.modulo_tareas.TareaDTO tareaDeActividad(@RequestParam Long categoriaId, @RequestParam Long subcategoriaId,
                                                                 @RequestParam(required = false) Integer clienteId) {
        return actividadService.obtener(SesionActual.idRequerido(), categoriaId, subcategoriaId, clienteId);
    }

    /** El tiempo de una tarea mes a mes. La ve quien puede ver la tarea. */
    @GetMapping("/meses/{tareaId}")
    public java.util.List<TiempoDTO.PorMes> porMeses(@PathVariable Long tareaId) {
        Integer usuario = SesionActual.idRequerido();
        if (!api.aura.config.AuraUserHolder.esAdmin() && !tareaService.puedeVerTarea(tareaId, usuario)) {
            throw new SecurityException("No tiene acceso a esta tarea");
        }
        return tiempoService.porMeses(tareaId);
    }

    /** Quién ha dedicado tiempo a las actividades internas: los seis meses que acaban en el de {@code hasta}. Solo administradores. */
    @GetMapping("/internas")
    public java.util.List<TiempoDTO.InternaPorMes> internas(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        SesionActual.exigirAdmin();
        return tiempoService.internasPorMes(java.time.YearMonth.from(hasta), 6);
    }

    /** El tiempo dedicado a cada cliente: los seis meses que acaban en el de {@code hasta}. Solo administradores. */
    @GetMapping("/clientes")
    public java.util.List<TiempoDTO.ClientePorMes> clientes(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        SesionActual.exigirAdmin();
        return tiempoService.clientesPorMes(java.time.YearMonth.from(hasta), 6);
    }

    @GetMapping("/activo")
    public TiempoDTO.Estado activo() {
        return tiempoService.estadoActual(SesionActual.idRequerido());
    }

    /** Horas por tarea entre dos fechas. Sin {@code usuarioId}, las del usuario de la sesión; las de otro, solo administradores. */
    @GetMapping("/resumen")
    public TiempoDTO.Resumen resumen(
            @RequestParam(required = false) Integer usuarioId,
            @RequestParam(required = false, defaultValue = "false") boolean todos,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        Integer actual = SesionActual.idRequerido();
        if (todos) {
            SesionActual.exigirAdmin();
            return tiempoService.resumen(null, desde, hasta);
        }
        Integer objetivo = usuarioId != null ? usuarioId : actual;
        SesionActual.exigirPropioOAdmin(objetivo);
        return tiempoService.resumen(objetivo, desde, hasta);
    }

    /** Datos de las gráficas de un trabajador: tiempo por categoría, tareas vencidas y desglose por franja horaria. */
    @GetMapping("/analisis")
    public api.aura.dto.modulo_tareas.AnalisisTiempoDTO.Analisis analisis(
            @RequestParam(required = false) Integer usuarioId,
            @RequestParam(required = false, defaultValue = "false") boolean todos,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        Integer actual = SesionActual.idRequerido();
        if (todos) {
            SesionActual.exigirAdmin();
            return analisisService.analizar(null, desde, hasta);
        }
        Integer objetivo = usuarioId != null ? usuarioId : actual;
        SesionActual.exigirPropioOAdmin(objetivo);
        return analisisService.analizar(objetivo, desde, hasta);
    }

    /** Horas, coste e ingreso atribuido (por horas) de cada trabajador, desglosado por cliente. Solo administradores. */
    @GetMapping("/rentabilidad-trabajadores")
    public api.aura.dto.modulo_tareas.AnalisisTiempoDTO.RentabilidadTrabajadores rentabilidadTrabajadores(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        SesionActual.exigirAdmin();
        return analisisService.rentabilidadTrabajadores(desde, hasta);
    }

    /**
     * Presupuesto anual de horas por cliente y cuota laborable de cada trabajador. Los administradores lo ven entero; el resto, solo su
     * propia jornada: sin clientes (tarifas y costes) y sin las horas de los demás.
     */
    @GetMapping("/presupuesto")
    public api.aura.dto.modulo_tareas.PresupuestoTiempoDTO.Presupuesto presupuesto(@RequestParam(required = false) Integer anio) {
        Integer actual = SesionActual.idRequerido();
        api.aura.dto.modulo_tareas.PresupuestoTiempoDTO.Presupuesto completo = presupuestoService.calcular(anio);
        if (api.aura.config.AuraUserHolder.esAdmin()) {
            return completo;
        }
        return api.aura.service.modulo_tareas.TareaTiempoPresupuestoService.soloTrabajador(completo, actual);
    }
}
