package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.TareaCupsDTO;
import api.aura.entity.PuntoSuministro;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaCups;
import api.aura.repository.PuntoSuministroRepository;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_TareaCupsRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * CUPS trabajados: cuando se trabaja una tarea de un cliente se anotan los puntos de suministro que se han mirado, para dejar constancia
 * de qué se hizo. No es tiempo por CUPS: la tarea sigue siendo la unidad de medida.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TareaCupsService {

    static final int MAX_POR_PETICION = 500;

    private final mt_TareaCupsRepository cupsRepository;
    private final mt_TareaRepository tareaRepository;
    private final UsuarioRepository usuarioRepository;
    private final PuntoSuministroRepository puntoSuministroRepository;

    /** Para saber si la tarea es una repetitiva compartida. */
    @org.springframework.beans.factory.annotation.Autowired
    private TareaService tareaService;

    /** CUPS marcados en la tarea, los más recientes primero. */
    public List<TareaCupsDTO.Marca> listar(Long tareaId) {
        existe(tareaId);
        return cupsRepository.deLaTarea(tareaId).stream()
                .map(c -> new TareaCupsDTO.Marca(c.getId(), c.getCups(), c.getUsuario().getId(), c.getUsuario().getNombre(), c.getFecha()))
                .toList();
    }

    /** Los CUPS del cliente de la tarea (activos), con cuáles ha marcado hoy esta persona. Sin cliente, ninguno. */
    public List<TareaCupsDTO.Disponible> disponibles(Long tareaId, Integer usuarioId) {
        mt_Tarea tarea = existe(tareaId);
        if (tarea.getClienteRelacionado() == null) {
            return List.of();
        }
        LocalDate hoy = LocalDate.now();
        Set<String> marcados = new LinkedHashSet<>();
        for (mt_TareaCups c : cupsRepository.deLaTarea(tareaId)) {
            if (c.getUsuario().getId().equals(usuarioId) && hoy.equals(c.getFecha())) {
                marcados.add(c.getCups());
            }
        }
        List<TareaCupsDTO.Disponible> salida = new ArrayList<>();
        for (PuntoSuministro p : puntoSuministroRepository.findActivosPorClienteId(tarea.getClienteRelacionado().getId())) {
            String direccion = p.getDireccion() == null ? "" : p.getDireccion();
            if (hay(p.getCUPSluz())) {
                salida.add(new TareaCupsDTO.Disponible(p.getCUPSluz(), "LUZ", direccion, marcados.contains(normalizar(p.getCUPSluz()))));
            }
            if (hay(p.getCUPSgas())) {
                salida.add(new TareaCupsDTO.Disponible(p.getCUPSgas(), "GAS", direccion, marcados.contains(normalizar(p.getCUPSgas()))));
            }
        }
        return salida;
    }

    /**
     * Anota los CUPS que ha mirado el usuario hoy en la tarea. Solo quien tiene la tarea asignada (o un administrador). Si la tarea tiene
     * cliente, cada CUPS debe ser de ese cliente. Los ya anotados hoy por la misma persona se saltan. Devuelve los que ha añadido.
     */
    @Transactional
    public List<TareaCupsDTO.Marca> marcar(Long tareaId, Integer usuarioId, boolean admin, List<String> cups) {
        mt_Tarea tarea = existe(tareaId);
        boolean suya = tarea.getUsuarioAsignado() != null && usuarioId.equals(tarea.getUsuarioAsignado().getId());
        if (!admin && !suya && !(tareaService != null && tareaService.esCompartida(tarea))) {
            throw new SecurityException("Solo se pueden anotar CUPS en las tareas asignadas a uno mismo");
        }
        if (cups == null || cups.isEmpty()) {
            throw new IllegalArgumentException("Indica al menos un CUPS");
        }
        if (cups.size() > MAX_POR_PETICION) {
            throw new IllegalArgumentException("No se pueden anotar más de " + MAX_POR_PETICION + " CUPS de una vez");
        }
        Set<String> permitidos = tarea.getClienteRelacionado() == null ? null : cupsDelCliente(tarea.getClienteRelacionado().getId());
        LocalDate hoy = LocalDate.now();
        LocalDateTime ahora = LocalDateTime.now();
        List<TareaCupsDTO.Marca> nuevas = new ArrayList<>();
        for (String bruto : new LinkedHashSet<>(cups)) {
            String c = normalizar(bruto);
            if (c == null || c.isEmpty()) {
                continue;
            }
            if (c.length() > 100) {
                throw new IllegalArgumentException("CUPS demasiado largo: " + bruto);
            }
            if (permitidos != null && !permitidos.contains(c)) {
                throw new IllegalArgumentException("El CUPS " + c + " no es de este cliente");
            }
            if (cupsRepository.existsByTarea_IdAndCupsAndUsuario_IdAndFecha(tareaId, c, usuarioId, hoy)) {
                continue;
            }
            mt_TareaCups guardada = cupsRepository.save(mt_TareaCups.builder()
                    .tarea(tarea)
                    .cups(c)
                    .usuario(usuarioRepository.getReferenceById(usuarioId))
                    .fecha(hoy)
                    .creadoEl(ahora)
                    .build());
            nuevas.add(new TareaCupsDTO.Marca(guardada.getId(), c, usuarioId, null, hoy));
        }
        return nuevas;
    }

    /** Quita una anotación. La puede quitar quien la hizo o un administrador. */
    @Transactional
    public void quitar(Long tareaId, Long marcaId, Integer usuarioId, boolean admin) {
        mt_TareaCups marca = cupsRepository.findById(marcaId)
                .filter(m -> m.getTarea().getId().equals(tareaId))
                .orElseThrow(() -> new IllegalArgumentException("Anotación no encontrada"));
        if (!admin && !marca.getUsuario().getId().equals(usuarioId)) {
            throw new SecurityException("Solo puede quitar sus propias anotaciones");
        }
        cupsRepository.delete(marca);
    }

    /** Todo lo que se ha hecho sobre un CUPS. Un administrador ve lo de todos; el resto, lo suyo. */
    public List<TareaCupsDTO.Historial> historial(String cups, Integer usuarioId, boolean admin) {
        String c = normalizar(cups);
        if (c == null || c.isEmpty()) {
            throw new IllegalArgumentException("Indica el CUPS");
        }
        List<mt_TareaCups> filas = admin ? cupsRepository.deUnCups(c) : cupsRepository.deUnCupsDe(c, usuarioId);
        return filas.stream().map(m -> new TareaCupsDTO.Historial(m.getId(), m.getTarea().getId(), m.getTarea().getTitulo(),
                m.getTarea().getClienteRelacionado() != null ? m.getTarea().getClienteRelacionado().getNombre() : null,
                m.getTarea().getSubcategoria() != null ? m.getTarea().getSubcategoria().getNombre() : null,
                m.getUsuario().getId(), m.getUsuario().getNombre(), m.getFecha())).toList();
    }

    private mt_Tarea existe(Long tareaId) {
        return tareaRepository.findById(tareaId).orElseThrow(() -> new IllegalArgumentException("Tarea no encontrada"));
    }

    private Set<String> cupsDelCliente(Integer clienteId) {
        Map<String, Boolean> todos = new LinkedHashMap<>();
        for (PuntoSuministro p : puntoSuministroRepository.findByClienteId(clienteId)) {
            if (hay(p.getCUPSluz())) todos.put(normalizar(p.getCUPSluz()), true);
            if (hay(p.getCUPSgas())) todos.put(normalizar(p.getCUPSgas()), true);
        }
        return todos.keySet();
    }

    private static boolean hay(String cups) {
        return cups != null && !cups.isBlank();
    }

    /** Sin espacios y en mayúsculas, para que «es0021…» y «ES0021 …» sean el mismo. */
    static String normalizar(String cups) {
        return cups == null ? null : cups.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }
}
