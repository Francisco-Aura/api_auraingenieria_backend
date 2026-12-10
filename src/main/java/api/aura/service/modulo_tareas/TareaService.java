package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.*;
import api.aura.entity.Cliente;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.*;
import api.aura.repository.ClienteRepository;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.*;
import api.aura.util.ArchivosTransaccion;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@Slf4j
public class TareaService {

    static final String MENSAJE_COMPLETADA_NO_SE_EDITA = "Una tarea completada no se puede editar: reábrela si hay que cambiarla";
    static final String MENSAJE_GENERAL_NO_SE_COMPLETA = "Es trabajo general que perdura: no se completa, solo se le imputa tiempo";
    static final String MENSAJE_COMPLETADA_NO_SE_ELIMINA = "Una tarea completada no se puede eliminar: es el registro de lo que se hizo";

    private final mt_TareaRepository tareaRepository;
    private final mt_TareaEstadoRepository estadoRepository;
    private final mt_CategoriaRepository categoriaRepository;
    private final mt_SubCategoriaRepository subCategoriaRepository;
    private final UsuarioRepository usuarioRepository;
    private final ClienteRepository clienteRepository;
    private final TareaNotificacionService notificacionService;
    private final TareaComentarioService comentarioService;
    private final mt_TareaHistorialRepository historialRepository;
    private final AdjuntoRepository adjuntoRepository;
    private final FileStorageService fileStorageService;
    private final mt_TareaTramoRepository tramoRepository;

    /** Workmeter (cronómetro de tareas): solo en local. Ver workmeter.activo en application.properties. */
    @org.springframework.beans.factory.annotation.Value("${workmeter.activo:false}")
    private boolean workmeterActivo;

    /** Tipo de trabajo de las subcategorías (Workmeter). Opcional: sin él, las tareas salen sin subcategoría. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TiposSubcategoria tiposSubcategoria;

    /** CIF de los clientes potenciales (Workmeter). Opcional, como el anterior. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TareaPotencialService potenciales;

    public List<TareaDTO> obtenerTodas() {
        return aDtos(tareaRepository.findAll());
    }

    /** Las asignadas a la persona y, con el Workmeter, las repetitivas compartidas, que son de todos. */
    public List<TareaDTO> obtenerPorUsuario(Integer usuarioId) {
        List<mt_Tarea> asignadas = tareaRepository.findByUsuarioAsignado_Id(usuarioId);
        if (!workmeterActivo) {
            return aDtos(asignadas);
        }
        LocalDateTime ahora = LocalDateTime.now();
        Long corriendo = tramoRepository.buscarAbierto(usuarioId)
                .filter(t -> !TareaTiempoService.terminado(t, ahora))
                .map(t -> t.getTarea().getId())
                .orElse(null);
        List<mt_Tarea> compartidas = tareaRepository.findByUsuarioAsignadoIsNullAndTareaProyectoIdIsNull().stream()
                .filter(this::esCompartida)
                .toList();
        List<mt_Tarea> todas = new ArrayList<>(asignadas);
        todas.addAll(compartidas);
        List<TareaDTO> dtos = aDtos(todas);
        // En su lista, «en curso» en una compartida es su cronómetro, no el de otra persona en la misma tarea,
        // y además del tiempo de todos recibe el suyo del mes
        LocalDateTime mes = ahora.toLocalDate().withDayOfMonth(1).atStartOfDay();
        Map<Long, List<mt_TareaTramo>> propios = tramoRepository.solapados(usuarioId, mes, mes.plusMonths(1)).stream()
                .collect(Collectors.groupingBy(t -> t.getTarea().getId()));
        dtos.subList(asignadas.size(), dtos.size()).forEach(dto -> {
            dto.setCronometroActivo(dto.getId().equals(corriendo));
            dto.setTiempoCronometroMesPropioSegundos(TareaTiempoService.segundosDelMes(propios.getOrDefault(dto.getId(), List.of()), ahora));
        });
        LocalDateTime hace30Dias = ahora.minusDays(30);
        Map<Long, List<mt_TareaTramo>> recientes = tramoRepository.solapados(usuarioId, hace30Dias, ahora).stream()
                .collect(Collectors.groupingBy(t -> t.getTarea().getId()));
        dtos.forEach(dto -> dto.setTiempoCronometroPropio30DiasSegundos(
                TareaTiempoService.segundosEnPeriodo(recientes.getOrDefault(dto.getId(), List.of()), hace30Dias, ahora, ahora)));
        return dtos;
    }

    /** Tarea repetitiva sin persona asignada: la ve, la cronometra y le anota CUPS cualquiera. */
    public boolean esCompartida(mt_Tarea tarea) {
        return tarea != null && tarea.getUsuarioAsignado() == null && tarea.getTareaProyectoId() == null && esTrabajoGeneral(tarea);
    }

    @Transactional(readOnly = true)
    public boolean esCompartida(Long tareaId) {
        return tareaRepository.findById(tareaId).map(this::esCompartida).orElse(false);
    }

    /**
     * Actividad interna del Workmeter (reuniones, bancos…): trabajo continuo que no va por clientes. Lo que se reparte a un cliente
     * (la facturación a clientes) deja de ser interno y cuenta como tiempo suyo.
     */
    public boolean esActividadInterna(mt_Tarea tarea) {
        return tarea != null && tarea.getTareaProyectoId() == null && tarea.getClienteRelacionado() == null
                && tarea.getClientePotencialNombre() == null && esTrabajoGeneral(tarea)
                && TareaClasificacionService.esInterna(tarea.getCategoria());
    }

    /** La tarea general de una actividad que va por clientes: trabajo continuo, sin cliente y que no es interno. */
    public boolean esGeneralSinCliente(mt_Tarea tarea) {
        return tarea != null && tarea.getTareaProyectoId() == null && tarea.getClienteRelacionado() == null
                && tarea.getClientePotencialNombre() == null && esTrabajoGeneral(tarea)
                && !TareaClasificacionService.esInterna(tarea.getCategoria());
    }

    /** La tarea «Varios clientes» de una actividad en tanda: sin cliente hasta que su tiempo se reparte. */
    public boolean esVariosClientes(mt_Tarea tarea) {
        return tarea != null && tarea.getTareaProyectoId() == null && tarea.getClienteRelacionado() == null
                && tarea.getClientePotencialNombre() == null && esTrabajoGeneral(tarea)
                && TareaClasificacionService.admiteVariosClientes(tarea.getCategoria(), tarea.getSubcategoria());
    }

    /** Alta de una tarea repetitiva compartida, creada sola (servicio contratado o actividad interna): con su historial y sin avisar a nadie. */
    @Transactional
    public mt_Tarea crearCompartida(mt_Tarea tarea, String origen) {
        estadoRepository.findByEstadoFinalFalseOrderByOrdenAsc().stream().findFirst().ifPresent(tarea::setEstado);
        mt_Tarea guardada = tareaRepository.save(tarea);
        registrarHistorial(guardada, guardada.getEstado(), null, LocalDateTime.now(), null, origen);
        return guardada;
    }

    /**
     * Si un usuario que no es administrador puede ver la tarea: la suya (asignada o creada
     * por él), una de la que le ha llegado un aviso (mención, comentario...) o una ligada a
     * un cliente (se ven desde la ficha del cliente). Las mismas que encuentra en pantalla;
     * antes cualquiera leía cualquier tarea por su número, con historial, comentarios y archivos.
     */
    @Transactional(readOnly = true)
    public boolean puedeVerTarea(Long tareaId, Integer usuarioId) {
        if (tareaId == null || usuarioId == null) return false;
        return tareaRepository.findById(tareaId)
                .map(t -> esDe(t.getUsuarioAsignado(), usuarioId)
                        || esDe(t.getUsuarioCreador(), usuarioId)
                        || t.getClienteRelacionado() != null
                        || notificacionService.tieneAvisoDe(tareaId, usuarioId))
                // Si no existe, que responda «no encontrada» quien la busque
                .orElse(true);
    }

    private static boolean esDe(Usuario usuario, Integer usuarioId) {
        return usuario != null && usuarioId.equals(usuario.getId());
    }

    public List<TareaDTO> obtenerPorCliente(Integer clienteId) {
        return aDtos(tareaRepository.findByClienteRelacionado_Id(clienteId));
    }

    public List<TareaDTO> obtenerIncidenciasPorCliente(Integer clienteId) {
        return aDtos(tareaRepository.findIncidenciasByClienteId(clienteId));
    }

    public TareaDTO obtenerPorId(Long id) {
        mt_Tarea tarea = tareaRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Tarea no encontrada"));
        return toDto(tarea, true);
    }

    @Transactional
    public void actualizarFijada(Long id, Boolean fijada) {
        mt_Tarea tarea = tareaRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Tarea no encontrada"));
        tarea.setFijada(fijada);
        tareaRepository.save(tarea);
    }

    @Transactional
    public TareaDTO crear(TareaDTO dto) {
        if (dto == null) {
            throw new IllegalArgumentException("Los datos de la tarea son obligatorios");
        }
        if (dto.getTitulo() == null || dto.getTitulo().isBlank()) {
            throw new IllegalArgumentException("El título de la tarea es obligatorio");
        }
        mt_Tarea tarea = mapearDesdeDto(new mt_Tarea(), dto, true);
        // El trabajo continuo es uno por tipo y cliente (o sin cliente) para todos: no se abre otro igual a mano
        if (esTrabajoGeneral(tarea) && tarea.getClientePotencialNombre() == null) {
            Cliente cliente = tarea.getClienteRelacionado();
            if (!tareaRepository.buscarCompartida(tarea.getCategoria().getId(), tarea.getSubcategoria().getId(),
                    cliente != null ? cliente.getId() : null).isEmpty()) {
                throw new IllegalArgumentException("«" + tarea.getSubcategoria().getNombre() + "»" + (cliente != null ? " de " + cliente.getNombre() : "")
                        + " ya está en Trabajo continuo, abierta para todos: no hace falta crearla");
            }
        }
        if (tarea.getEstado() == null) {
            estadoRepository.findByEstadoFinalFalseOrderByOrdenAsc().stream().findFirst()
                    .ifPresent(tarea::setEstado);
        }
        LocalDateTime ahora = LocalDateTime.now();
        if (tarea.getEstado() != null && Boolean.TRUE.equals(tarea.getEstado().getCuentaTiempo())) {
            tarea.setFechaInicioProgreso(ahora);
        }
        mt_Tarea guardada = tareaRepository.save(tarea);
        if (conCif()) {
            potenciales.guardar(guardada, dto.getClientePotencialCif(), null);
        }
        Integer usuarioAccionId = dto.getUsuarioAccionId() != null ? dto.getUsuarioAccionId() : dto.getUsuarioCreadorId();
        registrarHistorial(guardada, guardada.getEstado(),
                obtenerUsuarioAccion(usuarioAccionId, guardada.getUsuarioCreador()),
                ahora, null, "Creación de la tarea");
        // Con el autor, quien crea una tarea y se la asigna a sí mismo no se autonotifica
        notificacionService.notificarAsignacion(guardada, usuarioAccionId);
        return toDto(guardada, true);
    }

    /**
     * Copia de una tarea de un proyecto del Planificador: se guarda en el estado inicial y con su historial, sin avisar a nadie
     * (el Planificador ya avisa por grupo, y una tarea por paso inundaría de avisos de asignación).
     */
    @Transactional
    public mt_Tarea crearDeProyecto(mt_Tarea tarea) {
        if (tarea.getEstado() == null) {
            estadoRepository.findByEstadoFinalFalseOrderByOrdenAsc().stream().findFirst().ifPresent(tarea::setEstado);
        }
        LocalDateTime ahora = LocalDateTime.now();
        if (tarea.getEstado() != null && Boolean.TRUE.equals(tarea.getEstado().getCuentaTiempo())) {
            tarea.setFechaInicioProgreso(ahora);
        }
        mt_Tarea guardada = tareaRepository.save(tarea);
        registrarHistorial(guardada, guardada.getEstado(), guardada.getUsuarioCreador(), ahora, null, "Creación de la tarea desde el Planificador");
        return guardada;
    }

    /** Cambia el estado de la copia de una tarea del Planificador porque allí cambió; con su historial y sin avisos. */
    @Transactional
    public void cambiarEstadoDeProyecto(mt_Tarea tarea, mt_TareaEstado estado, String motivoBloqueo) {
        aplicarCambioEstado(tarea, estado, null, motivoBloqueo, "Cambio hecho en el Planificador");
        tareaRepository.save(tarea);
    }

    @Transactional
    public TareaDTO actualizar(Long id, TareaDTO dto) {
        if (dto == null) {
            throw new IllegalArgumentException("Los datos de la tarea son obligatorios");
        }
        // Por turno con un cambio de estado o el aviso de vencimiento de la misma tarea:
        // la edición guarda la tarea entera y pisaba lo que ellos acababan de cambiar
        tareaRepository.bloquear(id);
        mt_Tarea tarea = tareaRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Tarea no encontrada"));
        // Lo hecho no se reescribe: para cambiarla hay que reabrirla (cambio de estado)
        if (valorEstadoFinal(tarea)) {
            throw new IllegalArgumentException(MENSAJE_COMPLETADA_NO_SE_EDITA);
        }

        // Guardar valores anteriores para detectar cambios
        Integer usuarioAsignadoAnterior = tarea.getUsuarioAsignado() != null ? tarea.getUsuarioAsignado().getId()
                : null;
        String usuarioAsignadoNombreAnterior = tarea.getUsuarioAsignado() != null
                ? tarea.getUsuarioAsignado().getNombre()
                : null;
        Long estadoAnterior = tarea.getEstado() != null ? tarea.getEstado().getId() : null;
        String estadoNombreAnterior = tarea.getEstado() != null ? tarea.getEstado().getNombre() : null;
        String tituloAnterior = tarea.getTitulo();
        String descripcionAnterior = tarea.getDescripcion();
        LocalDateTime fechaVencimientoAnterior = tarea.getFechaVencimiento();
        Integer prioridadAnterior = tarea.getPrioridad();
        Long categoriaAnterior = tarea.getCategoria() != null ? tarea.getCategoria().getId() : null;
        String categoriaNombreAnterior = tarea.getCategoria() != null ? tarea.getCategoria().getNombre() : null;

        String potencialAnterior = tarea.getClientePotencialNombre();
        mt_Tarea mapeada = mapearDesdeDto(tarea, dto, false);
        // Si el formulario dejara la tarea en un estado final: el trabajo general no se completa (la transacción se deshace)
        exigirNoEsTrabajoGeneralSiEsFinal(mapeada);
        mt_Tarea actualizada = tareaRepository.save(mapeada);
        if (conCif()) {
            potenciales.guardar(actualizada, dto.getClientePotencialCif(), potencialAnterior);
        }

        // Detectar cada cambio específico
        Integer usuarioAsignadoNuevo = actualizada.getUsuarioAsignado() != null
                ? actualizada.getUsuarioAsignado().getId()
                : null;
        String usuarioAsignadoNombreNuevo = actualizada.getUsuarioAsignado() != null
                ? actualizada.getUsuarioAsignado().getNombre()
                : null;
        Long estadoNuevo = actualizada.getEstado() != null ? actualizada.getEstado().getId() : null;
        String estadoNombreNuevo = actualizada.getEstado() != null ? actualizada.getEstado().getNombre() : null;

        // ID del usuario que realiza la acción (para no auto-notificar). Los clientes
        // antiguos no lo envían: entonces se mantiene el creador como antes.
        Integer usuarioAccionId = dto.getUsuarioAccionId() != null ? dto.getUsuarioAccionId() : dto.getUsuarioCreadorId();

        // Si el usuario asignado cambió
        if (!java.util.Objects.equals(usuarioAsignadoNuevo, usuarioAsignadoAnterior)) {
            if (usuarioAsignadoNuevo != null) {
                log.debug("Notificando asignación de tarea a usuario {}", usuarioAsignadoNuevo);
                notificacionService.notificarAsignacion(actualizada, usuarioAccionId);
            }
        }

        // Si el estado cambió
        if (!java.util.Objects.equals(estadoNuevo, estadoAnterior)) {
            log.debug("Notificando cambio de estado de {} a {}", estadoNombreAnterior, estadoNombreNuevo);
            notificacionService.notificarCambioEstado(actualizada, estadoNombreNuevo, usuarioAccionId);
        }

        // Si el título cambió
        if (!java.util.Objects.equals(actualizada.getTitulo(), tituloAnterior)) {
            log.debug("Notificando cambio de título");
            notificacionService.notificarCampoEspecifico(actualizada, "TITULO",
                    String.format("Título modificado: '%s'", actualizada.getTitulo()), usuarioAccionId);
        }

        // Si la descripción cambió
        if (!java.util.Objects.equals(actualizada.getDescripcion(), descripcionAnterior)) {
            log.debug("Notificando cambio de descripción");
            notificacionService.notificarCampoEspecifico(actualizada, "DESCRIPCION",
                    "La descripción de la tarea fue actualizada", usuarioAccionId);
        }

        // Si la fecha de vencimiento cambió (comparar ignorando milisegundos)
        if (!sonFechasIguales(actualizada.getFechaVencimiento(), fechaVencimientoAnterior)) {
            log.debug("Notificando cambio de fecha de vencimiento");
            String fechaFormato = actualizada.getFechaVencimiento() != null ? actualizada.getFechaVencimiento()
                    .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")) : "sin fecha";
            notificacionService.notificarCampoEspecifico(actualizada, "FECHA_VENCIMIENTO",
                    String.format("Fecha de vencimiento: %s", fechaFormato), usuarioAccionId);

            // Reiniciar flag de notificación para que se notifique de nuevo 1h antes de la
            // nueva fecha
            actualizada.setNotificadoProximoVencimiento(false);
            tareaRepository.save(actualizada);
        }

        // Si la prioridad cambió
        if (!java.util.Objects.equals(actualizada.getPrioridad(), prioridadAnterior)) {
            log.debug("Notificando cambio de prioridad");
            String prioridad = obtenerNombrePrioridad(actualizada.getPrioridad());
            notificacionService.notificarCampoEspecifico(actualizada, "PRIORIDAD",
                    String.format("Prioridad cambiada a: %s", prioridad), usuarioAccionId);
        }

        // Si la categoría cambió
        Long categoriaNueva = actualizada.getCategoria() != null ? actualizada.getCategoria().getId() : null;
        String categoriaNombreNueva = actualizada.getCategoria() != null ? actualizada.getCategoria().getNombre()
                : null;
        if (!java.util.Objects.equals(categoriaNueva, categoriaAnterior)) {
            log.debug("Notificando cambio de categoría");
            String categoriaTexto = categoriaNombreNueva != null ? categoriaNombreNueva : "sin categoría";
            notificacionService.notificarCampoEspecifico(actualizada, "CATEGORIA",
                    String.format("Categoría: %s", categoriaTexto), usuarioAccionId);
        }

        return toDto(actualizada, true);
    }

    private String obtenerNombrePrioridad(Integer prioridad) {
        return TareaCalculos.obtenerNombrePrioridad(prioridad);
    }

    private boolean sonFechasIguales(LocalDateTime fecha1, LocalDateTime fecha2) {
        return TareaCalculos.sonFechasIguales(fecha1, fecha2);
    }

    /** true si la tarea existe y la creó un usuario administrador (nivel 1). */
    @Transactional(readOnly = true)
    public boolean creadaPorAdministrador(Long id) {
        return tareaRepository.findById(id)
                .map(t -> t.getUsuarioCreador() != null && Integer.valueOf(1).equals(t.getUsuarioCreador().getNivelAcceso()))
                .orElse(false);
    }

    @Transactional
    public void eliminar(Long id) {
        // Una tarea completada es el registro de lo que se hizo: no se borra, ni siquiera un administrador
        tareaRepository.findById(id).filter(this::valorEstadoFinal).ifPresent(t -> {
            throw new IllegalArgumentException(MENSAJE_COMPLETADA_NO_SE_ELIMINA);
        });
        // La copia de una tarea del Planificador se quita allí: si no, volvería a aparecer en la siguiente sincronización
        tareaRepository.findById(id).filter(t -> t.getTareaProyectoId() != null).ifPresent(t -> {
            throw new IllegalArgumentException("Esta tarea es del proyecto «" + t.getProyectoNombre() + "»: se elimina en el Planificador");
        });
        eliminarDeProyecto(id);
    }

    /** Elimina la tarea con todo lo suyo sin mirar de dónde viene (la sincronización con el Planificador retira así sus copias). */
    @Transactional
    public void eliminarDeProyecto(Long id) {
        // La fila queda bloqueada: el aviso de vencimiento no puede colar un historial
        // o una notificación entre el borrado de estos y el de la tarea
        tareaRepository.bloquear(id);
        // Archivos físicos de todos los adjuntos de la tarea: se borran cuando el
        // borrado en BD queda confirmado. Antes se borraban primero y, si después
        // fallaba el borrado de la tarea, esta seguía existiendo sin sus archivos.
        List<mt_Adjunto> adjuntos = adjuntoRepository.findByComentario_Tarea_Id(id);
        adjuntos.addAll(adjuntoRepository.findByTareaIdAndComentarioIsNull(id));
        for (mt_Adjunto adjunto : adjuntos) {
            String ruta = adjunto.getRutaArchivo();
            try {
                ArchivosTransaccion.borrarTrasConfirmar(ruta, () -> fileStorageService.eliminarArchivo(ruta));
            } catch (IOException e) {
                log.warn("No se pudo eliminar el archivo físico: {}", ruta, e);
            }
        }
        // Historial y avisos de la tarea: sus claves foráneas no borran en cascada y,
        // sin esto, eliminar una tarea con historial (todas lo tienen) fallaba con un
        // conflicto de datos.
        historialRepository.deleteByTareaId(id);
        notificacionService.eliminarPorTarea(id);
        // Eliminar la tarea (cascada eliminará comentarios y adjuntos en BD)
        tareaRepository.deleteById(id);
    }

    @Transactional
    public mt_Adjunto agregarAdjuntoDirecto(Long tareaId, org.springframework.web.multipart.MultipartFile file) throws IOException {
        mt_Tarea tarea = tareaRepository.findById(tareaId)
                .orElseThrow(() -> new IllegalArgumentException("Tarea no encontrada"));
        mt_Adjunto adjunto = fileStorageService.guardarAdjuntoTarea(file, tarea);
        return adjuntoRepository.save(adjunto);
    }

    @Transactional
    public TareaDTO cambiarEstado(Long tareaId, CambioEstadoRequest request) {
        if (request == null || request.getEstadoId() == null) {
            throw new IllegalArgumentException("El estado destino es obligatorio");
        }
        // Por turno: con dos «Completar» a la vez, el segundo ya ve la tarea completada
        // y no crea otra vez la siguiente repetición ni repite avisos e historial
        tareaRepository.bloquear(tareaId);
        mt_Tarea tarea = tareaRepository.findById(tareaId)
                .orElseThrow(() -> new IllegalArgumentException("Tarea no encontrada"));
        if (tarea.getTareaProyectoId() != null) {
            throw new IllegalArgumentException("El estado de esta tarea se cambia en el Planificador");
        }
        mt_TareaEstado estado = estadoRepository.findById(request.getEstadoId())
                .orElseThrow(() -> new IllegalArgumentException("Estado no encontrado"));

        if (tarea.getEstado() != null && tarea.getEstado().getId().equals(estado.getId())) {
            return toDto(tarea, true);
        }
        if (Boolean.TRUE.equals(estado.getEstadoFinal()) && esTrabajoGeneral(tarea)) {
            throw new IllegalArgumentException(MENSAJE_GENERAL_NO_SE_COMPLETA);
        }

        boolean eraFinal = valorEstadoFinal(tarea);
        Usuario usuarioAccion = obtenerUsuarioAccion(request.getUsuarioAccionId(), tarea.getUsuarioAsignado());
        aplicarCambioEstado(tarea, estado, usuarioAccion, request.getMotivoBloqueo(), request.getComentario());
        mt_Tarea guardada = tareaRepository.save(tarea);
        // Con el autor del cambio, la persona asignada no recibe avisos de sus propios cambios
        notificacionService.notificarCambioEstado(guardada, estado.getNombre(), request.getUsuarioAccionId());
        // Si el estado es final, notificar a los administradores
        if (Boolean.TRUE.equals(estado.getEstadoFinal())) {
            notificacionService.notificarCompletada(guardada, usuarioAccion);
            if (!eraFinal) {
                crearSiguienteRepeticion(guardada, usuarioAccion);
            }
        }
        return toDto(guardada, true);
    }

    public long contarActivasPorUsuario(Integer usuarioId) {
        return tareaRepository.countByUsuarioAsignado_IdAndEstado_EstadoFinalFalse(usuarioId);
    }

    public List<TareaDTO> obtenerVencidas() {
        LocalDateTime ahora = LocalDateTime.now();
        return aDtos(tareaRepository.findByEstado_EstadoFinalFalseAndFechaVencimientoBefore(ahora));
    }

    public List<TareaDTO> obtenerVencenHoy(Integer usuarioId, Integer nivelAcceso) {
        LocalDateTime inicioDia = LocalDate.now().atStartOfDay();
        LocalDateTime finDia = LocalDate.now().atTime(23, 59, 59);

        List<mt_Tarea> tareas;
        if (nivelAcceso != null && nivelAcceso == 1) {
            tareas = tareaRepository.findByEstado_EstadoFinalFalseAndFechaVencimientoBetween(inicioDia, finDia);
        } else {
            tareas = tareaRepository.findByUsuarioAsignado_IdAndEstado_EstadoFinalFalseAndFechaVencimientoBetween(usuarioId, inicioDia, finDia);
        }

        return aDtos(tareas);
    }

    /** Horizonte máximo de «por vencer» (10 años): cualquier uso real queda muy por debajo. */
    static final int MAX_DIAS_POR_VENCER = 3650;

    public List<TareaDTO> obtenerPorVencer(int dias) {
        if (dias < 0) {
            // El límite quedaría antes de ahora: nunca hay resultados (igual que antes,
            // pero sin consultar ni arriesgar una fecha fuera de rango)
            return List.of();
        }
        // Un valor enorme generaba una fecha imposible para la BD (error 500)
        int diasAcotados = Math.min(dias, MAX_DIAS_POR_VENCER);
        LocalDateTime desde = LocalDateTime.now();
        LocalDateTime hasta = LocalDate.now().plusDays(diasAcotados).atTime(23, 59, 59);
        return aDtos(tareaRepository.findByEstado_EstadoFinalFalseAndFechaVencimientoBetween(desde, hasta));
    }

    public EstadisticasTareasDTO obtenerEstadisticas(Integer usuarioId) {
        return obtenerEstadisticas(usuarioId, null);
    }

    public EstadisticasTareasDTO obtenerEstadisticas(Integer usuarioId, Integer nivelAcceso) {
        log.debug("Obteniendo estadísticas - Usuario ID: {}, Nivel de acceso: {}", usuarioId, nivelAcceso);

        // Si el usuario tiene nivel 1, ve TODAS las tareas
        List<mt_Tarea> tareas;
        if (nivelAcceso != null && nivelAcceso == 1) {
            log.debug("Nivel 1 detectado - mostrando TODAS las tareas");
            // Las repetitivas compartidas no son trabajo pendiente de nadie: no cuentan ni como pendientes ni como sin asignar
            tareas = tareaRepository.findAll().stream().filter(t -> !esCompartida(t)).collect(Collectors.toList());
        } else {
            tareas = tareaRepository.findByUsuarioAsignado_Id(usuarioId);
        }

        log.debug("Tareas encontradas: {}", tareas.size());

        long total = tareas.size();
        LocalDateTime ahora = LocalDateTime.now();

        // Métricas básicas
        long vencidas = tareas.stream()
                .filter(t -> Boolean.FALSE.equals(valorEstadoFinal(t)) && esVencida(t, ahora))
                .count();
        long enProgreso = tareas.stream()
                .filter(t -> Boolean.FALSE.equals(valorEstadoFinal(t)) && estadoCuentaTiempo(t))
                .count();
        long pendientes = tareas.stream()
                .filter(t -> Boolean.FALSE.equals(valorEstadoFinal(t)) && !estadoCuentaTiempo(t))
                .count();
        long tareasBloqueadas = tareas.stream()
                .filter(t -> t.getEstado() != null && Boolean.TRUE.equals(t.getEstado().getEsBloqueo()))
                .count();
        long completadas = tareas.stream()
                .filter(t -> Boolean.TRUE.equals(valorEstadoFinal(t)))
                .count();

        log.debug(
                "Métricas Básicas - Total: {}, Vencidas: {}, En Progreso: {}, Pendientes: {}, Completadas: {}, Bloqueadas: {}",
                total, vencidas, enProgreso, pendientes, completadas, tareasBloqueadas);

        // Semana en curso: lunes 00:00 hasta el domingo 23:59:59.999999999, extremos
        // incluidos. Antes se comparaba contra «inicioSemana - 1 día» y «finSemana + 1
        // día», una ventana de nueve días que metía en el recuento el domingo anterior
        // y el lunes siguiente.
        LocalDateTime inicioSemana = ahora.toLocalDate()
                .with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
                .atStartOfDay();
        LocalDateTime finSemana = inicioSemana.plusDays(6).with(java.time.LocalTime.MAX);

        // Tareas completadas ESTA SEMANA (por fecha de finalización)
        long completadasSemana = tareas.stream()
                .filter(t -> Boolean.TRUE.equals(valorEstadoFinal(t))
                        && TareaCalculos.dentroDe(t.getFechaFinalizacion(), inicioSemana, finSemana))
                .count();

        // Total de tareas de esta semana
        long totalSemana = completadasSemana + tareas.stream()
                .filter(t -> Boolean.FALSE.equals(valorEstadoFinal(t))
                        && TareaCalculos.dentroDe(t.getFechaVencimiento(), inicioSemana, finSemana))
                .count();

        // Métricas de tiempo
        long tiempoActivoTotal = tareas.stream()
                .mapToLong(t -> calcularDuracionActiva(t, ahora))
                .sum();
        long tiempoBloqueadoTotal = tareas.stream()
                .mapToLong(t -> {
                    long acumulado = Optional.ofNullable(t.getTiempoBloqueadoSegundos()).orElse(0L);
                    if (t.getFechaBloqueo() != null && t.getEstado() != null
                            && Boolean.TRUE.equals(t.getEstado().getEsBloqueo())) {
                        acumulado += segundosEntre(t.getFechaBloqueo(), ahora);
                    }
                    return acumulado;
                })
                .sum();
        long tiempoActivoPromedio = total == 0 ? 0 : tiempoActivoTotal / total;

        // NUEVAS MÉTRICAS DE PRODUCTIVIDAD

        // Tasa de completación: (completadas / (completadas + pendientes + enProgreso))
        // * 100
        long tareasAsignadas = completadas + pendientes + enProgreso;
        double tasaCompletacion = tareasAsignadas == 0 ? 0 : (double) completadas / tareasAsignadas * 100;
        log.debug("Tasa Completación: {}/{} = {}%", completadas, tareasAsignadas, tasaCompletacion);

        // Eficiencia: tareas completadas a tiempo vs tareas completadas
        long completadasATiempo = tareas.stream()
                .filter(t -> Boolean.TRUE.equals(valorEstadoFinal(t)) &&
                        t.getFechaFinalizacion() != null &&
                        t.getFechaVencimiento() != null &&
                        (t.getFechaFinalizacion().isBefore(t.getFechaVencimiento()) ||
                                t.getFechaFinalizacion().isEqual(t.getFechaVencimiento())))
                .count();
        double eficiencia = completadas == 0 ? 0 : (double) completadasATiempo / completadas * 100;

        // Delay promedio en días para tareas vencidas
        List<mt_Tarea> tareasVencidasList = tareas.stream()
                .filter(t -> Boolean.FALSE.equals(valorEstadoFinal(t)) && esVencida(t, ahora))
                .collect(Collectors.toList());
        double delayPromedioDias = tareasVencidasList.isEmpty() ? 0
                : tareasVencidasList.stream()
                        .mapToLong(t -> Duration.between(t.getFechaVencimiento(), ahora).toDays())
                        .average()
                        .orElse(0);
        log.debug("Tareas Vencidas: {}, Delay Promedio: {} días", tareasVencidasList.size(), delayPromedioDias);

        log.debug("Tareas Bloqueadas: {}", tareasBloqueadas);

        // Tareas próximas a vencer (próximos 3 días)
        LocalDateTime proximosTresDias = ahora.plusDays(3);
        long tareasProximasAVencer = tareas.stream()
                .filter(t -> Boolean.FALSE.equals(valorEstadoFinal(t)) &&
                        t.getFechaVencimiento() != null &&
                        t.getFechaVencimiento().isAfter(ahora) &&
                        t.getFechaVencimiento().isBefore(proximosTresDias))
                .count();
        log.debug("Tareas Próximas a Vencer: {}", tareasProximasAVencer);

        // Prioridad promedio de las tareas pendientes
        double prioridadPromedioPendientes = tareas.stream()
                .filter(t -> Boolean.FALSE.equals(valorEstadoFinal(t)))
                .mapToInt(t -> Optional.ofNullable(t.getPrioridad()).orElse(2))
                .average()
                .orElse(2.0);

        // Tareas sin asignar (no completadas y sin usuario asignado)
        long tareasSinAsignar = tareas.stream()
                .filter(t -> Boolean.FALSE.equals(valorEstadoFinal(t)) && t.getUsuarioAsignado() == null)
                .count();
        log.debug("Tareas Sin Asignar: {}", tareasSinAsignar);

        return EstadisticasTareasDTO.builder()
                .totalTareas(total)
                .tareasPendientes(pendientes)
                .tareasEnProgreso(enProgreso)
                .tareasCompletadas(completadas)
                .tareasVencidas(vencidas)
                .tareasBloqueadas(tareasBloqueadas)
                .tareasCompletadasSemana(completadasSemana)
                .totalTareasSemana(totalSemana)
                .tiempoActivoTotalSegundos(tiempoActivoTotal)
                .tiempoActivoPromedioSegundos(tiempoActivoPromedio)
                .tiempoBloqueadoTotalSegundos(tiempoBloqueadoTotal)
                // Nuevas métricas
                .tasaCompletacion(tasaCompletacion)
                .eficiencia(eficiencia)
                .delayPromedioDias(delayPromedioDias)
                .tareasBloqueadasPeriodo(tareasBloqueadas)
                .tareasProximasAVencer(tareasProximasAVencer)
                .prioridadPromedioPendientes(prioridadPromedioPendientes)
                .tareasSinAsignar(tareasSinAsignar)
                .build();
    }

    public List<EstadoTareaDTO> obtenerEstados(boolean soloNoFinales) {
        List<mt_TareaEstado> estados = soloNoFinales ? estadoRepository.findByEstadoFinalFalseOrderByOrdenAsc()
                : estadoRepository.findAllByOrderByOrdenAsc();
        return estados.stream().map(this::toDtoEstado).collect(Collectors.toList());
    }

    public List<CategoriaDTO> obtenerCategorias() {
        return categoriaRepository.findByActivoTrueOrderByNombreAsc().stream()
                .map(this::toDtoCategoria)
                .collect(Collectors.toList());
    }

    public CategoriaDTO obtenerCategoria(Long id) {
        mt_Categoria categoria = categoriaRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Categoría no encontrada"));
        return toDtoCategoria(categoria);
    }

    public List<SubCategoriaDTO> obtenerSubCategoriasPorCategoria(Long categoriaId) {
        return categoriaRepository.findById(categoriaId)
                .map(mt_Categoria::getSubcategorias)
                .orElseThrow(() -> new IllegalArgumentException("Categoría no encontrada"))
                .stream().filter(mt_SubCategoria::getActivo)
                .map(this::toDtoSubCategoria).collect(Collectors.toList());
    }

    public List<SubCategoriaDTO> obtenerTodasSubcategorias() {
        return subCategoriaRepository.findByActivoTrueOrderByNombreAsc().stream()
                .map(this::toDtoSubCategoria).collect(Collectors.toList());
    }

    public List<TareaHistorialDTO> obtenerHistorial(Long tareaId) {
        if (!tareaRepository.existsById(tareaId)) {
            throw new IllegalArgumentException("Tarea no encontrada");
        }
        return historialRepository.findByTarea_IdOrderByFechaInicioDescIdDesc(tareaId).stream()
                .map(this::toDtoHistorial)
                .collect(Collectors.toList());
    }

    private mt_Tarea mapearDesdeDto(mt_Tarea tarea, TareaDTO dto, boolean esCreacion) {
        if (!esCreacion && tarea.getTareaProyectoId() != null) {
            // Copia de una tarea del Planificador: allí mandan el título, la descripción, las fechas, la categoría y el cliente; aquí
            // solo se cambia lo propio de esta pantalla (quién la hace, la prioridad, los avisos y fijarla)
            tarea.setPrioridad(Optional.ofNullable(dto.getPrioridad()).orElse(2));
            tarea.setNotificar(Boolean.TRUE.equals(dto.getNotificar()));
            tarea.setEnviarCorreo(Boolean.TRUE.equals(dto.getEnviarCorreo()));
            tarea.setFijada(Boolean.TRUE.equals(dto.getFijada()));
            tarea.setUsuarioAsignado(dto.getUsuarioAsignadoId() != null
                    ? usuarioRepository.findById(dto.getUsuarioAsignadoId())
                            .orElseThrow(() -> new IllegalArgumentException("Usuario asignado inexistente"))
                    : null);
            return tarea;
        }
        tarea.setTitulo(dto.getTitulo());
        tarea.setDescripcion(dto.getDescripcion());
        tarea.setPrioridad(Optional.ofNullable(dto.getPrioridad()).orElse(2));
        tarea.setNotificar(Boolean.TRUE.equals(dto.getNotificar()));
        tarea.setEnviarCorreo(Boolean.TRUE.equals(dto.getEnviarCorreo()));
        tarea.setFijada(Boolean.TRUE.equals(dto.getFijada()));
        tarea.setRepetir(dto.getRepetir());
        tarea.setFechaInicio(dto.getFechaInicio());
        tarea.setFechaVencimiento(dto.getFechaVencimiento());

        tarea.setUsuarioAsignado(dto.getUsuarioAsignadoId() != null
                ? usuarioRepository.findById(dto.getUsuarioAsignadoId())
                        .orElseThrow(() -> new IllegalArgumentException("Usuario asignado inexistente"))
                : null);

        // El creador se fija al crear (el controlador pone el usuario de la sesión).
        // Al editar se conserva el que tiene la tarea: el valor del cuerpo se ignora,
        // así nadie puede atribuir una tarea existente a otra persona. El formulario
        // ya envía el creador actual, por lo que para el usuario no cambia nada.
        if (esCreacion && dto.getUsuarioCreadorId() != null) {
            Usuario creador = usuarioRepository.findById(dto.getUsuarioCreadorId())
                    .orElseThrow(() -> new IllegalArgumentException("Usuario creador inexistente"));
            tarea.setUsuarioCreador(creador);
        }
        if (dto.getClienteRelacionadoId() != null) {
            Cliente cliente = clienteRepository.findById(dto.getClienteRelacionadoId())
                    .orElseThrow(() -> new IllegalArgumentException("Cliente inexistente"));
            tarea.setClienteRelacionado(cliente);
            tarea.setClientePotencialNombre(null);
        } else {
            tarea.setClienteRelacionado(null);
            // Nombre libre para cliente potencial (no registrado en BD)
            tarea.setClientePotencialNombre(
                    dto.getClientePotencialNombre() != null && !dto.getClientePotencialNombre().isBlank()
                            ? dto.getClientePotencialNombre().trim()
                            : null);
        }
        // CUPS asociado al punto de suministro (null = GENERAL)
        tarea.setCups(dto.getCups() != null && !dto.getCups().isBlank() ? dto.getCups().trim() : null);
        if (esCreacion) {
            if (dto.getEstadoId() != null) {
                mt_TareaEstado estado = estadoRepository.findById(dto.getEstadoId())
                        .orElseThrow(() -> new IllegalArgumentException("Estado inexistente"));
                tarea.setEstado(estado);
            } else if (tarea.getEstado() == null) {
                estadoRepository.findByEstadoFinalFalseOrderByOrdenAsc().stream().findFirst()
                        .ifPresent(tarea::setEstado);
            }
        }
        if (dto.getCategoriaId() != null) {
            mt_Categoria categoria = categoriaRepository.findById(dto.getCategoriaId())
                    .orElseThrow(() -> new IllegalArgumentException("Categoría inexistente"));
            tarea.setCategoria(categoria);
        } else {
            tarea.setCategoria(null);
        }
        if (dto.getSubcategoriaId() != null) {
            mt_SubCategoria subCategoria = subCategoriaRepository.findById(dto.getSubcategoriaId())
                    .orElseThrow(() -> new IllegalArgumentException("Subcategoría inexistente"));
            // Validar que la subcategoría pertenece a la categoría seleccionada (relación
            // ManyToMany)
            if (tarea.getCategoria() != null && subCategoria.getCategorias() != null
                    && !subCategoria.getCategorias().isEmpty()
                    && subCategoria.getCategorias().stream()
                            .noneMatch(cat -> cat.getId().equals(tarea.getCategoria().getId()))) {
                throw new IllegalArgumentException("La subcategoría no pertenece a la categoría seleccionada");
            }
            tarea.setSubcategoria(subCategoria);
        } else {
            tarea.setSubcategoria(null);
        }
        // El trabajo continuo lo puede hacer cualquiera: venga lo que venga, no se asigna a nadie
        if (esTrabajoGeneral(tarea)) {
            tarea.setUsuarioAsignado(null);
        }
        return tarea;
    }

    /** Una lista de tareas. Con el Workmeter, los tiempos y los CIF de todas se leen en una sola consulta cada uno. */
    private List<TareaDTO> aDtos(List<mt_Tarea> tareas) {
        if (!workmeterActivo || tareas.isEmpty()) {
            return tareas.stream().map(tarea -> toDto(tarea, false, List.of())).collect(Collectors.toList());
        }
        Map<Long, List<mt_TareaTramo>> tramos = tramoRepository.deLasTareas(tareas.stream().map(mt_Tarea::getId).toList())
                .stream().collect(Collectors.groupingBy(t -> t.getTarea().getId()));
        return ponerCifs(tareas.stream()
                .map(tarea -> toDto(tarea, false, tramos.getOrDefault(tarea.getId(), List.of())))
                .collect(Collectors.toList()));
    }

    private TareaDTO toDto(mt_Tarea tarea, boolean includeComentarios) {
        List<mt_TareaTramo> tramos = workmeterActivo && tarea.getId() != null ? tramoRepository.deLaTarea(tarea.getId()) : List.of();
        TareaDTO dto = toDto(tarea, includeComentarios, tramos);
        ponerCifs(List.of(dto));
        return dto;
    }

    private boolean conCif() {
        return workmeterActivo && potenciales != null;
    }

    private List<TareaDTO> ponerCifs(List<TareaDTO> dtos) {
        if (conCif()) {
            List<TareaDTO> dePotenciales = dtos.stream().filter(d -> d.getId() != null && d.getClientePotencialNombre() != null).toList();
            Map<Long, String> cifs = potenciales.cifs(dePotenciales.stream().map(TareaDTO::getId).toList());
            dePotenciales.forEach(d -> d.setClientePotencialCif(cifs.get(d.getId())));
        }
        return dtos;
    }

    private TareaDTO toDto(mt_Tarea tarea, boolean includeComentarios, List<mt_TareaTramo> tramos) {
        LocalDateTime ahora = LocalDateTime.now();
        List<ComentarioDTO> comentarios = includeComentarios && tarea.getId() != null
                ? comentarioService.obtenerPorTarea(tarea.getId())
                : List.of();
        long duracionActiva = calcularDuracionActiva(tarea, ahora);
        Long tiempoCronometro = null;
        Long tiempoDelMes = null;
        Boolean cronometroActivo = null;
        if (workmeterActivo && tarea.getId() != null) {
            tiempoCronometro = TareaTiempoService.segundosTotales(tramos, ahora);
            tiempoDelMes = TareaTiempoService.segundosDelMes(tramos, ahora);
            cronometroActivo = tramos.stream().anyMatch(t -> t.getFin() == null && !TareaTiempoService.terminado(t, ahora));
        }
        Long duracionTotal = tarea.getFechaCreacion() == null ? null : calcularDuracionTotal(tarea, ahora);
        long tiempoBloqueado = Optional.ofNullable(tarea.getTiempoBloqueadoSegundos()).orElse(0L);
        if (tarea.getFechaBloqueo() != null && tarea.getEstado() != null
                && Boolean.TRUE.equals(tarea.getEstado().getEsBloqueo())) {
            tiempoBloqueado += segundosEntre(tarea.getFechaBloqueo(), ahora);
        }
        return TareaDTO.builder()
                .id(tarea.getId())
                .titulo(tarea.getTitulo())
                .descripcion(tarea.getDescripcion())
                .prioridad(tarea.getPrioridad())
                .notificar(tarea.getNotificar())
                .enviarCorreo(tarea.getEnviarCorreo())
                .repetir(tarea.getRepetir())
                .fechaInicio(tarea.getFechaInicio())
                .fechaVencimiento(tarea.getFechaVencimiento())
                .fechaFinalizacion(tarea.getFechaFinalizacion())
                .fechaCreacion(tarea.getFechaCreacion())
                .fechaActualizacion(tarea.getFechaActualizacion())
                .estadoId(tarea.getEstado() != null ? tarea.getEstado().getId() : null)
                .estadoNombre(tarea.getEstado() != null ? tarea.getEstado().getNombre() : null)
                .estadoColor(tarea.getEstado() != null ? tarea.getEstado().getColorHex() : null)
                .estadoFinal(valorEstadoFinal(tarea))
                .estadoBloqueo(tarea.getEstado() != null ? tarea.getEstado().getEsBloqueo() : null)
                .usuarioAsignadoId(tarea.getUsuarioAsignado() != null ? tarea.getUsuarioAsignado().getId() : null)
                .usuarioAsignadoNombre(
                        tarea.getUsuarioAsignado() != null ? tarea.getUsuarioAsignado().getNombre() : null)
                .usuarioCreadorId(tarea.getUsuarioCreador() != null ? tarea.getUsuarioCreador().getId() : null)
                .usuarioCreadorNombre(tarea.getUsuarioCreador() != null ? tarea.getUsuarioCreador().getNombre() : null)
                .nivelAccesoCreador(
                        tarea.getUsuarioCreador() != null ? tarea.getUsuarioCreador().getNivelAcceso() : null)
                .clienteRelacionadoId(
                        tarea.getClienteRelacionado() != null ? tarea.getClienteRelacionado().getId() : null)
                .clienteRelacionadoNombre(
                        tarea.getClienteRelacionado() != null ? tarea.getClienteRelacionado().getNombre() : null)
                .clientePotencialNombre(tarea.getClientePotencialNombre())
                .cups(tarea.getCups())
                .proyectoId(tarea.getProyectoId())
                .proyectoNombre(tarea.getProyectoNombre())
                .tareaProyectoId(tarea.getTareaProyectoId())
                .categoriaId(tarea.getCategoria() != null ? tarea.getCategoria().getId() : null)
                .categoriaNombre(tarea.getCategoria() != null ? tarea.getCategoria().getNombre() : null)
                .subcategoriaId(tarea.getSubcategoria() != null ? tarea.getSubcategoria().getId() : null)
                .subcategoriaNombre(tarea.getSubcategoria() != null ? tarea.getSubcategoria().getNombre() : null)
                .subcategoriaCodigo(tarea.getSubcategoria() != null ? tarea.getSubcategoria().getCodigo() : null)
                .tipoSubcategoria(workmeterActivo && tiposSubcategoria != null
                        ? tiposSubcategoria.de(tarea.getCategoria() != null ? tarea.getCategoria().getId() : null,
                                tarea.getSubcategoria() != null ? tarea.getSubcategoria().getId() : null)
                        : null)
                .actividadInterna(esActividadInterna(tarea) ? Boolean.TRUE : null)
                .variosClientes(esVariosClientes(tarea) ? Boolean.TRUE : null)
                .vencida(esVencida(tarea, ahora))
                .fijada(tarea.getFijada())
                .comentarios(comentarios)
                .duracionActivaSegundos(duracionActiva)
                .tiempoCronometroSegundos(tiempoCronometro)
                .tiempoCronometroMesSegundos(tiempoDelMes)
                .cronometroActivo(cronometroActivo)
                .duracionTotalSegundos(duracionTotal)
                .tiempoBloqueadoSegundos(tiempoBloqueado)
                .totalBloqueos(tarea.getTotalBloqueos())
                .fechaInicioProgreso(tarea.getFechaInicioProgreso())
                .motivoBloqueo(tarea.getMotivoBloqueo())
                .fechaBloqueo(tarea.getFechaBloqueo())
                .usuarioBloqueoId(tarea.getUsuarioBloqueo() != null ? tarea.getUsuarioBloqueo().getId() : null)
                .usuarioBloqueoNombre(tarea.getUsuarioBloqueo() != null ? tarea.getUsuarioBloqueo().getNombre() : null)
                .build();
    }

    private boolean esVencida(mt_Tarea tarea, LocalDateTime referencia) {
        return tarea.getFechaVencimiento() != null && tarea.getFechaVencimiento().isBefore(referencia)
                && Boolean.FALSE.equals(valorEstadoFinal(tarea));
    }

    private boolean valorEstadoFinal(mt_Tarea tarea) {
        return tarea.getEstado() != null && Boolean.TRUE.equals(tarea.getEstado().getEstadoFinal());
    }

    private boolean estadoCuentaTiempo(mt_Tarea tarea) {
        return tarea.getEstado() != null && Boolean.TRUE.equals(tarea.getEstado().getCuentaTiempo());
    }

    private long calcularDuracionActiva(mt_Tarea tarea, LocalDateTime referencia) {
        long base = Optional.ofNullable(tarea.getDuracionActivaSegundos()).orElse(0L);
        if (tarea.getFechaInicioProgreso() != null && estadoCuentaTiempo(tarea)) {
            base += segundosEntre(tarea.getFechaInicioProgreso(), referencia);
        }
        return base;
    }

    private long calcularDuracionTotal(mt_Tarea tarea, LocalDateTime referencia) {
        if (tarea.getFechaCreacion() == null) {
            return 0L;
        }
        LocalDateTime fin = tarea.getFechaFinalizacion() != null ? tarea.getFechaFinalizacion() : referencia;
        return segundosEntre(tarea.getFechaCreacion(), fin);
    }

    private EstadoTareaDTO toDtoEstado(mt_TareaEstado estado) {
        return EstadoTareaDTO.builder()
                .id(estado.getId())
                .nombre(estado.getNombre())
                .colorHex(estado.getColorHex())
                .estadoFinal(estado.getEstadoFinal())
                .cuentaTiempo(estado.getCuentaTiempo())
                .estadoBloqueo(estado.getEsBloqueo())
                .build();
    }

    private CategoriaDTO toDtoCategoria(mt_Categoria categoria) {
        List<SubCategoriaDTO> subCategorias = categoria.getSubcategorias() == null ? List.of()
                : categoria.getSubcategorias().stream()
                        .filter(mt_SubCategoria::getActivo)
                        .map(this::toDtoSubCategoria)
                        .collect(Collectors.toList());
        return CategoriaDTO.builder()
                .id(categoria.getId())
                .nombre(categoria.getNombre())
                .codigo(categoria.getCodigo())
                .descripcion(categoria.getDescripcion())
                .subcategorias(subCategorias)
                .build();
    }

    private SubCategoriaDTO toDtoSubCategoria(mt_SubCategoria subCategoria) {
        return SubCategoriaDTO.builder()
                .id(subCategoria.getId())
                .nombre(subCategoria.getNombre())
                .codigo(subCategoria.getCodigo())
                .build();
    }

    /** Trabajo general (llamadas, incidencias de telemedida…): perdura, no se completa. Solo con el Workmeter activo. */
    private boolean esTrabajoGeneral(mt_Tarea tarea) {
        return workmeterActivo && tiposSubcategoria != null && tarea.getCategoria() != null && tarea.getSubcategoria() != null
                && tiposSubcategoria.esGeneral(tarea.getCategoria().getId(), tarea.getSubcategoria().getId());
    }

    private void exigirNoEsTrabajoGeneralSiEsFinal(mt_Tarea tarea) {
        if (valorEstadoFinal(tarea) && esTrabajoGeneral(tarea)) {
            throw new IllegalArgumentException(MENSAJE_GENERAL_NO_SE_COMPLETA);
        }
    }

    private void aplicarCambioEstado(mt_Tarea tarea, mt_TareaEstado nuevoEstado, Usuario usuarioAccion,
            String motivoBloqueo, String comentario) {
        if (Boolean.TRUE.equals(nuevoEstado.getEsBloqueo()) && (motivoBloqueo == null || motivoBloqueo.isBlank())) {
            throw new IllegalArgumentException("Es necesario detallar el motivo del bloqueo");
        }
        // La columna admite 255: más largo fallaba al guardar (o se cortaba sin avisar)
        if (Boolean.TRUE.equals(nuevoEstado.getEsBloqueo()) && motivoBloqueo.length() > MOTIVO_BLOQUEO_MAX) {
            throw new IllegalArgumentException("El motivo del bloqueo no puede tener más de " + MOTIVO_BLOQUEO_MAX + " caracteres");
        }

        LocalDateTime ahora = LocalDateTime.now();
        cerrarHistorialAbierto(tarea, ahora);

        tarea.setEstado(nuevoEstado);
        if (Boolean.TRUE.equals(nuevoEstado.getEstadoFinal())) {
            tarea.setFechaFinalizacion(ahora);
        } else if (tarea.getFechaFinalizacion() != null) {
            tarea.setFechaFinalizacion(null);
        }

        if (Boolean.TRUE.equals(nuevoEstado.getCuentaTiempo())) {
            tarea.setFechaInicioProgreso(ahora);
        } else {
            tarea.setFechaInicioProgreso(null);
        }

        if (Boolean.TRUE.equals(nuevoEstado.getEsBloqueo())) {
            tarea.setMotivoBloqueo(motivoBloqueo);
            tarea.setFechaBloqueo(ahora);
            tarea.setTotalBloqueos(Optional.ofNullable(tarea.getTotalBloqueos()).orElse(0) + 1);
            tarea.setUsuarioBloqueo(usuarioAccion);
        } else {
            tarea.setMotivoBloqueo(null);
            tarea.setFechaBloqueo(null);
            tarea.setUsuarioBloqueo(null);
        }

        registrarHistorial(tarea, nuevoEstado, usuarioAccion, ahora, motivoBloqueo, comentario);
    }

    static final int MOTIVO_BLOQUEO_MAX = 255;

    /** Comentario con el que nace cada repetición; enlaza con la tarea de la que sale. */
    static final String MARCA_REPETICION = "Repetición de la tarea #";

    /**
     * «Repetir»: al completar una tarea periódica se crea la siguiente con el mismo
     * contenido y las fechas desplazadas un periodo. Si ya existe (se reabrió y se
     * volvió a completar), no se duplica.
     */
    private void crearSiguienteRepeticion(mt_Tarea tarea, Usuario usuarioAccion) {
        String periodo = periodoRepeticion(tarea.getRepetir());
        if (periodo == null) {
            return;
        }
        // Su repetición ya se creó (la tarea se reabrió y se volvió a completar). Sin
        // vencimiento, la fecha de referencia es la de finalización y cambiaba al
        // completarla otra vez, así que la comprobación por fecha no bastaba.
        if (historialRepository.countByComentario(MARCA_REPETICION + tarea.getId()) > 0) {
            return;
        }
        LocalDateTime base = tarea.getFechaVencimiento() != null ? tarea.getFechaVencimiento() : tarea.getFechaFinalizacion();
        // Las dos fechas recorren la misma cadena de repeticiones: se busca en la BD una sola vez
        java.util.Map<Long, java.util.Optional<mt_Tarea>> anteriores = new java.util.HashMap<>();
        LocalDateTime vencimiento = siguienteFecha(base, periodo, diaDeLaSerie(tarea, base, periodo, mt_Tarea::getFechaVencimiento, anteriores));
        Integer clienteId = tarea.getClienteRelacionado() != null ? tarea.getClienteRelacionado().getId() : null;
        Integer usuarioId = tarea.getUsuarioAsignado() != null ? tarea.getUsuarioAsignado().getId() : null;
        if (tareaRepository.contarRepeticiones(tarea.getId(), tarea.getTitulo(), vencimiento, clienteId, usuarioId) > 0) {
            return;
        }
        LocalDateTime inicio = tarea.getFechaInicio() == null ? null
                : siguienteFecha(tarea.getFechaInicio(), periodo, diaDeLaSerie(tarea, tarea.getFechaInicio(), periodo, mt_Tarea::getFechaInicio, anteriores));
        mt_TareaEstado inicial = estadoRepository.findByEstadoFinalFalseOrderByOrdenAsc().stream().findFirst().orElse(null);
        mt_Tarea nueva = mt_Tarea.builder()
                .titulo(tarea.getTitulo())
                .descripcion(tarea.getDescripcion())
                .prioridad(tarea.getPrioridad())
                .notificar(tarea.getNotificar())
                .enviarCorreo(tarea.getEnviarCorreo())
                .fijada(tarea.getFijada())
                .repetir(tarea.getRepetir())
                .fechaInicio(inicio)
                .fechaVencimiento(vencimiento)
                .estado(inicial)
                .usuarioAsignado(tarea.getUsuarioAsignado())
                .usuarioCreador(tarea.getUsuarioCreador())
                .clienteRelacionado(tarea.getClienteRelacionado())
                .clientePotencialNombre(tarea.getClientePotencialNombre())
                .cups(tarea.getCups())
                .categoria(tarea.getCategoria())
                .subcategoria(tarea.getSubcategoria())
                .build();
        mt_Tarea guardada = tareaRepository.save(nueva);
        if (conCif()) {
            potenciales.copiar(tarea.getId(), guardada.getId());
        }
        registrarHistorial(guardada, inicial, usuarioAccion, LocalDateTime.now(), null,
                MARCA_REPETICION + tarea.getId());
        notificacionService.notificarAsignacion(guardada, usuarioAccion != null ? usuarioAccion.getId() : null);
    }

    private static String periodoRepeticion(String repetir) {
        if (repetir == null) {
            return null;
        }
        String periodo = repetir.trim().toLowerCase(java.util.Locale.ROOT);
        return java.util.Set.of("diario", "semanal").contains(periodo) || MESES_DEL_PERIODO.containsKey(periodo) ? periodo : null;
    }

    /** Cuántos meses avanza cada periodo que se mide en meses. */
    private static final java.util.Map<String, Integer> MESES_DEL_PERIODO = java.util.Map.of("mensual", 1, "trimestral", 3, "semestral", 6, "anual", 12);

    /**
     * Fecha siguiente de la serie. En las que avanzan por meses (de mensual a anual) se respeta el día de la
     * serie: una tarea del 31 pasa al 28 de febrero y vuelve al 31 en marzo (antes se
     * quedaba en el 28 para siempre); una del 29 de febrero vuelve al 29 en bisiesto.
     */
    static LocalDateTime siguienteFecha(LocalDateTime fecha, String periodo, int diaDeLaSerie) {
        return switch (periodo) {
            case "diario" -> fecha.plusDays(1);
            case "semanal" -> fecha.plusWeeks(1);
            default -> MESES_DEL_PERIODO.containsKey(periodo) ? conDia(fecha.plusMonths(MESES_DEL_PERIODO.get(periodo)), diaDeLaSerie) : null;
        };
    }

    private static LocalDateTime conDia(LocalDateTime fecha, int dia) {
        return fecha.withDayOfMonth(Math.min(Math.max(dia, 1), fecha.toLocalDate().lengthOfMonth()));
    }

    /**
     * Día del mes de la serie (solo cuenta en las que avanzan por meses). Una fecha en el
     * último día de su mes puede venir recortada (el 30 de abril de una tarea del 31) y una
     * del 28, además, haberse quedado así con la versión anterior: en esos dos casos se
     * sigue hacia atrás la cadena de repeticiones mientras los días no bajen y se toma el
     * mayor. Así una serie que ya se había quedado en el 28 vuelve sola a su día. Cualquier
     * otra fecha (también el 29 o el 30 puestos a mano) es el día de la serie, y si alguien
     * cambió la fecha a mano (no es la que salía sola de la tarea previa), manda la fecha nueva.
     */
    private int diaDeLaSerie(mt_Tarea tarea, LocalDateTime base, String periodo,
            java.util.function.Function<mt_Tarea, LocalDateTime> fechaDe,
            java.util.Map<Long, java.util.Optional<mt_Tarea>> anteriores) {
        int dia = base.getDayOfMonth();
        if (!MESES_DEL_PERIODO.containsKey(periodo)) return dia;
        mt_Tarea actual = tarea;
        LocalDateTime fecha = base;
        for (int saltos = 0; saltos < 60 && dia < 31 && puedeEstarRecortada(fecha); saltos++) {
            mt_Tarea anterior = actual.getId() == null ? null
                    : anteriores.computeIfAbsent(actual.getId(), id -> java.util.Optional.ofNullable(tareaAnterior(id))).orElse(null);
            if (anterior == null || fechaDe.apply(anterior) == null) break;
            LocalDateTime fechaAnterior = fechaDe.apply(anterior);
            if (fechaAnterior.getDayOfMonth() < fecha.getDayOfMonth()) break;
            // Solo se sigue si esta fecha pudo salir sola de la anterior (mismo mes y sin bajar
            // del día que daba la versión de antes). Si no, alguien la puso a mano: manda ella
            java.time.LocalDate generada = fechaAnterior.toLocalDate().plusMonths(MESES_DEL_PERIODO.get(periodo));
            if (!java.time.YearMonth.from(generada).equals(java.time.YearMonth.from(fecha))
                    || fecha.getDayOfMonth() < generada.getDayOfMonth()) break;
            dia = Math.max(dia, fechaAnterior.getDayOfMonth());
            actual = anterior;
            fecha = fechaAnterior;
        }
        return dia;
    }

    private static boolean puedeEstarRecortada(LocalDateTime fecha) {
        int dia = fecha.getDayOfMonth();
        return dia == 28 || dia == fecha.toLocalDate().lengthOfMonth();
    }

    /** La tarea de la que salió esta repetición (por el comentario con el que nació). */
    private mt_Tarea tareaAnterior(Long tareaId) {
        for (String comentario : historialRepository.comentariosQueEmpiezanPor(tareaId, MARCA_REPETICION + "%")) {
            try {
                Long id = Long.valueOf(comentario.substring(MARCA_REPETICION.length()).trim());
                return tareaRepository.findById(id).orElse(null);
            } catch (NumberFormatException ignorado) {
                // comentario con otro formato: se prueba el siguiente
            }
        }
        return null;
    }

    private void cerrarHistorialAbierto(mt_Tarea tarea, LocalDateTime referencia) {
        historialRepository.findTopByTarea_IdOrderByFechaInicioDescIdDesc(tarea.getId()).ifPresent(historial -> {
            if (historial.getFechaFin() == null) {
                historial.setFechaFin(referencia);
                if (Boolean.TRUE.equals(historial.getEstado().getCuentaTiempo())
                        && historial.getFechaInicio() != null) {
                    long segundos = segundosEntre(historial.getFechaInicio(), referencia);
                    historial.setDuracionActivaSegundos(segundos);
                    tarea.setDuracionActivaSegundos(
                            Optional.ofNullable(tarea.getDuracionActivaSegundos()).orElse(0L) + segundos);
                }
                if (Boolean.TRUE.equals(historial.getEstado().getEsBloqueo()) && historial.getFechaInicio() != null) {
                    long segundosBloqueo = segundosEntre(historial.getFechaInicio(), referencia);
                    historial.setTiempoBloqueoSegundos(segundosBloqueo);
                    tarea.setTiempoBloqueadoSegundos(
                            Optional.ofNullable(tarea.getTiempoBloqueadoSegundos()).orElse(0L) + segundosBloqueo);
                }
                historialRepository.save(historial);
            }
        });
    }

    private void registrarHistorial(mt_Tarea tarea, mt_TareaEstado estado, Usuario usuarioAccion, LocalDateTime fecha,
            String motivoBloqueo, String comentario) {
        if (estado == null) {
            return;
        }
        mt_TareaHistorial nuevo = mt_TareaHistorial.builder()
                .tarea(tarea)
                .estado(estado)
                .usuarioAccion(usuarioAccion)
                .fechaInicio(fecha)
                .motivoBloqueo(Boolean.TRUE.equals(estado.getEsBloqueo()) ? motivoBloqueo : null)
                .comentario(comentario)
                .build();
        historialRepository.save(nuevo);
    }

    private Usuario obtenerUsuarioAccion(Integer id, Usuario fallback) {
        if (id == null) {
            return fallback;
        }
        return usuarioRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado"));
    }

    private long segundosEntre(LocalDateTime inicio, LocalDateTime fin) {
        return TareaCalculos.segundosEntre(inicio, fin);
    }

    private TareaHistorialDTO toDtoHistorial(mt_TareaHistorial historial) {
        mt_TareaEstado estado = historial.getEstado();
        Usuario usuario = historial.getUsuarioAccion();
        return TareaHistorialDTO.builder()
                .id(historial.getId())
                .estadoId(estado != null ? estado.getId() : null)
                .estadoNombre(estado != null ? estado.getNombre() : null)
                .estadoColor(estado != null ? estado.getColorHex() : null)
                .estadoCuentaTiempo(estado != null ? estado.getCuentaTiempo() : null)
                .estadoBloqueo(estado != null ? estado.getEsBloqueo() : null)
                .fechaInicio(historial.getFechaInicio())
                .fechaFin(historial.getFechaFin())
                .duracionActivaSegundos(historial.getDuracionActivaSegundos())
                .tiempoBloqueoSegundos(historial.getTiempoBloqueoSegundos())
                .motivoBloqueo(historial.getMotivoBloqueo())
                .comentario(historial.getComentario())
                .usuarioId(usuario != null ? usuario.getId() : null)
                .usuarioNombre(usuario != null ? usuario.getNombre() : null)
                .build();
    }
}
