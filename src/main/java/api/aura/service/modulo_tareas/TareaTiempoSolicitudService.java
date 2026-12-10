package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.TiempoAjusteDTO;
import api.aura.dto.modulo_tareas.TiempoSolicitudDTO;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaAjuste;
import api.aura.entity.modulo_tareas.mt_TareaSolicitud;
import api.aura.entity.modulo_tareas.mt_TareaTramo;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaSolicitudRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Solicitudes de cambio del tiempo. Un usuario pide sobre su tiempo una de las operaciones de {@link TareaTiempoAjusteService}; se
 * comprueba al pedirla, pero no cambia nada hasta que un administrador la aprueba. Aprobar aplica el ajuste (que vuelve a
 * comprobarse, porque el día puede haber cambiado) con el administrador como autor.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TareaTiempoSolicitudService {

    private static final String TITULO_AVISO = "Cambio de tiempo";
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private final mt_TareaSolicitudRepository solicitudRepository;
    private final TareaTiempoAjusteService ajusteService;
    private final mt_TareaRepository tareaRepository;
    private final UsuarioRepository usuarioRepository;
    private final TareaService tareaService;
    private final TareaNotificacionService notificacionService;

    /** Quién se entera de las solicitudes: una sola persona, no todo el nivel 1. Por nombre (pruebas en local) o, sin él, por id. */
    @Value("${workmeter.solicitudes.avisar-id:6}")
    private Integer avisarId;
    @Value("${workmeter.solicitudes.avisar-nombre:}")
    private String avisarNombre;

    /** Guarda lo que pide el usuario y avisa a quien lleva las solicitudes. */
    @Transactional
    public TiempoSolicitudDTO.Solicitud crear(Integer usuarioId, TiempoSolicitudDTO.NuevaRequest r) {
        if (r == null || r.getTipo() == null) {
            throw new IllegalArgumentException("Indica qué cambio quieres pedir");
        }
        Usuario usuario = usuarioRepository.findById(usuarioId)
                .orElseThrow(() -> new IllegalArgumentException("El usuario no existe"));
        mt_TareaSolicitud solicitud = switch (r.getTipo()) {
            case mt_TareaAjuste.REDISTRIBUIR -> pedirReparto(usuarioId, r);
            case mt_TareaAjuste.ANADIR -> pedirPeriodo(usuarioId, r);
            case mt_TareaAjuste.QUITAR_ANADIDO -> pedirQuitar(usuarioId, r);
            default -> throw new IllegalArgumentException("Tipo de cambio desconocido");
        };
        solicitud.setUsuarioId(usuarioId);
        solicitud.setTipo(r.getTipo());
        solicitud.setMotivo(TareaTiempoAjusteService.motivo(r.getMotivo()));
        solicitud.setEstado(mt_TareaSolicitud.PENDIENTE);
        solicitud.setCreadaEl(LocalDateTime.now());
        mt_TareaSolicitud guardada = solicitudRepository.save(solicitud);

        TiempoSolicitudDTO.Solicitud dto = dtos(List.of(guardada)).get(0);
        String mensaje = usuario.getNombre() + " pide " + describir(dto)
                + (dto.getMotivo() != null ? " · " + dto.getMotivo() : "");
        Optional<Usuario> destinatario = destinatarioDeAvisos();
        if (destinatario.isEmpty()) {
            log.warn("Solicitud de tiempo {} sin avisar: no existe el usuario configurado en workmeter.solicitudes", guardada.getId());
        }
        destinatario.filter(u -> !u.getId().equals(usuarioId))
                .ifPresent(u -> notificacionService.notificarTiempo(u, TITULO_AVISO, mensaje, enlace(guardada)));
        return dto;
    }

    /** Cuántas esperan respuesta, para el punto rojo del menú: solo se le enseña a quien recibe los avisos. */
    public long pendientesDeAviso(Integer usuarioId) {
        boolean esQuienLasLleva = destinatarioDeAvisos().map(u -> u.getId().equals(usuarioId)).orElse(false);
        return esQuienLasLleva ? solicitudRepository.countByEstado(mt_TareaSolicitud.PENDIENTE) : 0;
    }

    private Optional<Usuario> destinatarioDeAvisos() {
        return avisarNombre.isBlank()
                ? usuarioRepository.findById(avisarId)
                : usuarioRepository.findFirstByNombreIgnoreCase(avisarNombre.trim());
    }

    private mt_TareaSolicitud pedirReparto(Integer usuarioId, TiempoSolicitudDTO.NuevaRequest r) {
        mt_TareaTramo tramo = ajusteService.comprobarRedistribuir(usuarioId, r.getFecha(), r.getOrigenTareaId(),
                r.getDestinoTareaId(), r.getMinutos(), r.getTramoId(), r.isDesdeInicio());
        return mt_TareaSolicitud.builder()
                // Las horas del tramo elegido, para que quien lo aprueba sepa cuál es
                .tramoId(r.getTramoId())
                .desdeInicio(r.isDesdeInicio())
                .inicio(tramo == null ? null : tramo.getInicio())
                .fin(tramo == null ? null : tramo.getFin())
                .dia(r.getFecha())
                .tareaOrigenId(r.getOrigenTareaId())
                .tareaDestinoId(r.getDestinoTareaId())
                .segundos(r.getMinutos() * 60L)
                .build();
    }

    private mt_TareaSolicitud pedirPeriodo(Integer usuarioId, TiempoSolicitudDTO.NuevaRequest r) {
        ajusteService.comprobarAnadir(usuarioId, r.getDestinoTareaId(), r.getInicio(), r.getFin());
        mt_Tarea tarea = tareaRepository.findById(r.getDestinoTareaId())
                .orElseThrow(() -> new IllegalArgumentException("La tarea no existe"));
        boolean suya = tarea.getUsuarioAsignado() != null ? usuarioId.equals(tarea.getUsuarioAsignado().getId())
                : tareaService.esCompartida(tarea);
        if (!suya) {
            throw new SecurityException("Solo se puede pedir tiempo en las tareas propias y en las de trabajo continuo");
        }
        return mt_TareaSolicitud.builder()
                .dia(r.getInicio().toLocalDate())
                .tareaDestinoId(r.getDestinoTareaId())
                .inicio(r.getInicio())
                .fin(r.getFin())
                .segundos(Duration.between(r.getInicio(), r.getFin()).getSeconds())
                .build();
    }

    private mt_TareaSolicitud pedirQuitar(Integer usuarioId, TiempoSolicitudDTO.NuevaRequest r) {
        if (r.getTramoId() == null) {
            throw new IllegalArgumentException("Indica qué tiempo quieres quitar");
        }
        mt_TareaTramo tramo = ajusteService.tramoAnadido(r.getTramoId());
        if (!usuarioId.equals(tramo.getUsuario().getId())) {
            throw new SecurityException("Solo se pueden pedir cambios del tiempo propio");
        }
        if (solicitudRepository.existsByTramoIdAndTipoAndEstado(tramo.getId(), mt_TareaAjuste.QUITAR_ANADIDO,
                mt_TareaSolicitud.PENDIENTE)) {
            throw new IllegalStateException("Ya has pedido quitar ese tiempo");
        }
        return mt_TareaSolicitud.builder()
                .dia(tramo.getInicio().toLocalDate())
                .tareaOrigenId(tramo.getTarea().getId())
                .tramoId(tramo.getId())
                .inicio(tramo.getInicio())
                .fin(tramo.getFin())
                .segundos(Duration.between(tramo.getInicio(), tramo.getFin()).getSeconds())
                .build();
    }

    /** Todas las de un usuario sobre un día, resueltas o no. */
    public List<TiempoSolicitudDTO.Solicitud> delDia(Integer usuarioId, LocalDate fecha) {
        if (usuarioId == null || fecha == null) {
            throw new IllegalArgumentException("Faltan datos: usuario y día");
        }
        return dtos(solicitudRepository.findByUsuarioIdAndDiaOrderByCreadaElDescIdDesc(usuarioId, fecha));
    }

    /** Las que esperan respuesta: las de un usuario o, con {@code usuarioId} nulo, las de todos. */
    public List<TiempoSolicitudDTO.Solicitud> pendientes(Integer usuarioId) {
        return dtos(usuarioId == null
                ? solicitudRepository.findByEstadoOrderByCreadaElAscIdAsc(mt_TareaSolicitud.PENDIENTE)
                : solicitudRepository.findByUsuarioIdAndEstadoOrderByCreadaElAscIdAsc(usuarioId, mt_TareaSolicitud.PENDIENTE));
    }

    /** Aplica lo pedido y devuelve cómo queda el día. Si ya no se puede aplicar, sigue pendiente. */
    @Transactional
    public TiempoAjusteDTO.Dia aprobar(Integer adminId, Long id) {
        mt_TareaSolicitud s = pendiente(id);
        TiempoAjusteDTO.Dia dia = switch (s.getTipo()) {
            case mt_TareaAjuste.REDISTRIBUIR -> {
                exigirTareas(s.getTareaOrigenId(), s.getTareaDestinoId());
                yield ajusteService.redistribuir(adminId, s.getUsuarioId(), s.getDia(), s.getTareaOrigenId(),
                        s.getTareaDestinoId(), (int) (s.getSegundos() / 60), s.getMotivo(), s.getTramoId(),
                        Boolean.TRUE.equals(s.getDesdeInicio()));
            }
            case mt_TareaAjuste.ANADIR -> {
                exigirTareas(s.getTareaDestinoId());
                yield ajusteService.anadir(adminId, s.getUsuarioId(), s.getTareaDestinoId(), s.getInicio(), s.getFin(),
                        s.getMotivo());
            }
            default -> ajusteService.quitarAnadido(adminId, s.getTramoId());
        };
        resolver(s, adminId, mt_TareaSolicitud.APROBADA, null);
        return dia;
    }

    @Transactional
    public TiempoSolicitudDTO.Solicitud rechazar(Integer adminId, Long id, String respuesta) {
        mt_TareaSolicitud s = pendiente(id);
        resolver(s, adminId, mt_TareaSolicitud.RECHAZADA, TareaTiempoAjusteService.motivo(respuesta));
        return dtos(List.of(s)).get(0);
    }

    /** El propio usuario retira lo que pidió mientras nadie lo ha resuelto. */
    @Transactional
    public void retirar(Integer usuarioId, Long id) {
        mt_TareaSolicitud s = pendiente(id);
        if (!s.getUsuarioId().equals(usuarioId)) {
            throw new SecurityException("Solo puede retirar la solicitud quien la hizo");
        }
        solicitudRepository.delete(s);
    }

    private mt_TareaSolicitud pendiente(Long id) {
        mt_TareaSolicitud s = solicitudRepository.bloquear(id)
                .orElseThrow(() -> new IllegalArgumentException("La solicitud no existe"));
        if (!mt_TareaSolicitud.PENDIENTE.equals(s.getEstado())) {
            throw new IllegalStateException("La solicitud ya está resuelta");
        }
        return s;
    }

    private static void exigirTareas(Long... ids) {
        for (Long id : ids) {
            if (id == null) {
                throw new IllegalStateException("La tarea de la solicitud ya no existe: solo se puede rechazar");
            }
        }
    }

    private void resolver(mt_TareaSolicitud s, Integer adminId, String estado, String respuesta) {
        s.setEstado(estado);
        s.setResueltaPor(adminId);
        s.setResueltaEl(LocalDateTime.now());
        s.setRespuesta(respuesta);
        solicitudRepository.save(s);
        if (adminId.equals(s.getUsuarioId())) {
            return;
        }
        String mensaje = (mt_TareaSolicitud.APROBADA.equals(estado) ? "Aprobado: " : "Rechazado: ")
                + describir(dtos(List.of(s)).get(0)) + (respuesta != null ? " · " + respuesta : "");
        usuarioRepository.findById(s.getUsuarioId())
                .ifPresent(u -> notificacionService.notificarTiempo(u, TITULO_AVISO, mensaje, enlace(s)));
    }

    /** «pasar 20 min de «A» a «B» (04/12)», para los avisos. */
    private static String describir(TiempoSolicitudDTO.Solicitud s) {
        long min = Math.round(s.getSegundos() / 60.0);
        String dia = " (" + s.getDia().format(DIA) + ")";
        return switch (s.getTipo()) {
            case mt_TareaAjuste.REDISTRIBUIR -> "pasar " + min + " min de " + nombre(s.getTareaOrigenTitulo()) + " a "
                    + nombre(s.getTareaDestinoTitulo()) + dia;
            case mt_TareaAjuste.ANADIR -> "añadir " + s.getInicio().format(HORA) + "–" + s.getFin().format(HORA) + " a "
                    + nombre(s.getTareaDestinoTitulo()) + dia;
            default -> "quitar " + min + " min añadidos a " + nombre(s.getTareaOrigenTitulo()) + dia;
        };
    }

    /** Los títulos admiten 200 caracteres y el aviso 255: se acortan para que quepa lo demás. */
    private static String nombre(String titulo) {
        if (titulo == null) {
            return "una tarea borrada";
        }
        return "«" + (titulo.length() > 60 ? titulo.substring(0, 59) + "…" : titulo) + "»";
    }

    private static String enlace(mt_TareaSolicitud s) {
        return "usuarioId=" + s.getUsuarioId() + "&fecha=" + s.getDia();
    }

    private List<TiempoSolicitudDTO.Solicitud> dtos(List<mt_TareaSolicitud> solicitudes) {
        if (solicitudes.isEmpty()) {
            return List.of();
        }
        Set<Integer> personas = new HashSet<>();
        Set<Long> ids = new HashSet<>();
        for (mt_TareaSolicitud s : solicitudes) {
            personas.add(s.getUsuarioId());
            personas.add(s.getResueltaPor());
            ids.add(s.getTareaOrigenId());
            ids.add(s.getTareaDestinoId());
        }
        personas.removeIf(Objects::isNull);
        ids.removeIf(Objects::isNull);
        Map<Integer, String> nombres = new HashMap<>();
        usuarioRepository.findAllById(personas).forEach(u -> nombres.put(u.getId(), u.getNombre()));
        Map<Long, String> titulos = new HashMap<>();
        tareaRepository.findAllById(ids).forEach(t -> titulos.put(t.getId(), t.getTitulo()));
        return solicitudes.stream()
                .map(s -> new TiempoSolicitudDTO.Solicitud(s.getId(), s.getUsuarioId(), nombres.get(s.getUsuarioId()), s.getDia(),
                        s.getTipo(), s.getTareaOrigenId(), titulos.get(s.getTareaOrigenId()), s.getTareaDestinoId(),
                        titulos.get(s.getTareaDestinoId()), s.getTramoId(), Boolean.TRUE.equals(s.getDesdeInicio()), s.getInicio(), s.getFin(), s.getSegundos(),
                        s.getMotivo(), s.getEstado(), s.getCreadaEl(), nombres.get(s.getResueltaPor()), s.getResueltaEl(),
                        s.getRespuesta()))
                .toList();
    }
}
