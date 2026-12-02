package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.CosteHoraDTO;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_CosteHora;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_CosteHoraRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Coste por hora de cada trabajador con histórico (solo administradores; lo exige el controlador). Cada registro vale desde su
 * fecha hasta que otro posterior lo sustituya, así un cambio de sueldo no reescribe la rentabilidad de los meses pasados.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TareaTiempoCosteService {

    static final BigDecimal MAX_EUROS_HORA = new BigDecimal("1000");

    private final mt_CosteHoraRepository costeRepository;
    private final UsuarioRepository usuarioRepository;

    /** Todos los trabajadores, con su coste de hoy y su histórico. */
    public List<CosteHoraDTO.Trabajador> listar() {
        Map<Integer, List<mt_CosteHora>> porUsuario = new HashMap<>();
        for (mt_CosteHora c : costeRepository.findAllByOrderByUsuarioIdAscDesdeDesc()) {
            porUsuario.computeIfAbsent(c.getUsuarioId(), k -> new ArrayList<>()).add(c);
        }
        Map<Integer, String> autores = new HashMap<>();
        List<Usuario> usuarios = usuarioRepository.findAll();
        usuarios.forEach(u -> autores.put(u.getId(), u.getNombre()));
        LocalDate hoy = LocalDate.now();
        return usuarios.stream()
                .sorted(Comparator.comparing(u -> String.valueOf(u.getNombre()).toLowerCase()))
                .map(u -> {
                    List<mt_CosteHora> costes = porUsuario.getOrDefault(u.getId(), List.of());
                    List<CosteHoraDTO.Tramo> historial = costes.stream()
                            .map(c -> new CosteHoraDTO.Tramo(c.getId(), c.getDesde(), c.getEurosHora(), autores.get(c.getAutorId())))
                            .toList();
                    return new CosteHoraDTO.Trabajador(u.getId(), u.getNombre(), costeVigente(costes, hoy), historial);
                })
                .toList();
    }

    /** Fija el coste de un trabajador desde una fecha; si ya había uno para esa fecha, lo cambia. */
    @Transactional
    public List<CosteHoraDTO.Trabajador> guardar(Integer autorId, Integer usuarioId, LocalDate desde, BigDecimal eurosHora) {
        if (usuarioId == null || desde == null || eurosHora == null) {
            throw new IllegalArgumentException("Faltan datos: trabajador, fecha y coste por hora");
        }
        if (eurosHora.signum() < 0 || eurosHora.compareTo(MAX_EUROS_HORA) > 0) {
            throw new IllegalArgumentException("El coste por hora debe estar entre 0 y " + MAX_EUROS_HORA + " €");
        }
        usuarioRepository.findById(usuarioId).orElseThrow(() -> new IllegalArgumentException("El trabajador no existe"));
        BigDecimal valor = eurosHora.setScale(2, java.math.RoundingMode.HALF_UP);
        mt_CosteHora coste = costeRepository.findByUsuarioIdAndDesde(usuarioId, desde).orElseGet(() -> mt_CosteHora.builder()
                .usuarioId(usuarioId).desde(desde).build());
        coste.setEurosHora(valor);
        coste.setAutorId(autorId);
        coste.setCreadoEl(LocalDateTime.now());
        costeRepository.save(coste);
        return listar();
    }

    @Transactional
    public List<CosteHoraDTO.Trabajador> eliminar(Long id) {
        if (!costeRepository.existsById(id)) {
            throw new IllegalArgumentException("El coste no existe");
        }
        costeRepository.deleteById(id);
        return listar();
    }

    /**
     * Coste por hora vigente un día: el del registro más reciente cuya fecha no sea posterior a ese día. {@code costes} son
     * los de un solo trabajador, en cualquier orden. Devuelve null si todavía no tenía ninguno.
     */
    public static BigDecimal costeVigente(List<mt_CosteHora> costes, LocalDate dia) {
        mt_CosteHora vigente = null;
        for (mt_CosteHora c : costes) {
            if (!c.getDesde().isAfter(dia) && (vigente == null || c.getDesde().isAfter(vigente.getDesde()))) {
                vigente = c;
            }
        }
        return vigente == null ? null : vigente.getEurosHora();
    }
}
