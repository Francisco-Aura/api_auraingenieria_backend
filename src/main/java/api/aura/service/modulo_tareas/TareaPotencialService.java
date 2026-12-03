package api.aura.service.modulo_tareas;

import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaPotencial;
import api.aura.repository.ClienteRepository;
import api.aura.repository.modulo_tareas.mt_TareaPotencialRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Workmeter: el CIF de los clientes potenciales de las tareas, que es lo que los identifica (el nombre es texto libre). */
@Service
@RequiredArgsConstructor
public class TareaPotencialService {

    private static final Pattern FORMATO = Pattern.compile("[A-Z0-9]{8,20}");

    private final mt_TareaPotencialRepository potenciales;
    private final ClienteRepository clientes;

    /** Un potencial identificado: su CIF y el nombre que se le puso la última vez. */
    public record Identidad(String cif, String nombre) {
    }

    /** Como se compara un CIF en toda la intranet: en mayúsculas y sin espacios, puntos ni guiones. */
    static String normalizar(String cif) {
        return cif == null ? "" : cif.replaceAll("[\\s.-]", "").toUpperCase(Locale.ROOT);
    }

    /**
     * Deja el CIF de una tarea ya guardada como corresponde, y con él el de las demás de su potencial. Con {@code recibido} nulo (quien
     * guarda no lo manda) se conserva; si la tarea no tiene o cambia de nombre, toma el del potencial que ya se llame así. En blanco, se
     * quita. Una tarea que ya no es de un potencial lo pierde.
     */
    public void guardar(mt_Tarea tarea, String recibido, String nombreAnterior) {
        String nombre = tarea.getClientePotencialNombre();
        Optional<mt_TareaPotencial> actual = potenciales.findById(tarea.getId());
        if (nombre == null || (recibido != null && normalizar(recibido).isEmpty())) {
            actual.ifPresent(potenciales::delete);
            return;
        }
        boolean otroNombre = nombreAnterior != null && !nombreAnterior.equalsIgnoreCase(nombre);
        if (recibido == null) {
            if (actual.isEmpty() || otroNombre) {
                cifDelNombre(tarea).ifPresentOrElse(
                        cif -> potenciales.save(new mt_TareaPotencial(tarea.getId(), cif)),
                        () -> actual.ifPresent(potenciales::delete));
            }
            return;
        }
        String cif = normalizar(recibido);
        String anterior = actual.map(mt_TareaPotencial::getCif).orElse(null);
        // El que ya tenía no se vuelve a comprobar: si el potencial se ha dado de alta después, la tarea se sigue pudiendo editar
        if (!cif.equals(anterior)) {
            if (!FORMATO.matcher(cif).matches()) {
                throw new IllegalArgumentException("El CIF «" + recibido.strip() + "» no es válido: debe tener entre 8 y 20 letras y números");
            }
            clientes.buscarPorCifNormalizado(cif).stream().findFirst().ifPresent(c -> {
                throw new IllegalArgumentException("El CIF " + cif + " es de «" + c.getNombre() + "», que ya está registrado: elige «Cliente registrado»");
            });
            potenciales.save(new mt_TareaPotencial(tarea.getId(), cif));
        }
        extender(tarea, cif, otroNombre ? null : anterior);
    }

    /**
     * Un CIF vale para el potencial entero: pasa a sus demás tareas que no tengan ninguno y, si se está corrigiendo, a las que tenían el
     * anterior. Si con ese nombre hay además otro CIF distinto, las que no tienen ninguno se dejan: no se sabe de cuál de los dos son.
     */
    private void extender(mt_Tarea tarea, String cif, String anterior) {
        List<Object[]> otras = delMismoNombre(tarea);
        boolean dudoso = otras.stream().map(f -> (String) f[1]).anyMatch(c -> c != null && !c.equals(cif) && !c.equals(anterior));
        potenciales.saveAll(otras.stream()
                .filter(f -> f[1] == null ? !dudoso : f[1].equals(anterior) && !cif.equals(anterior))
                .map(f -> new mt_TareaPotencial((Long) f[0], cif))
                .toList());
    }

    /** El CIF con el que ya se conoce a un potencial con el nombre de esa tarea, si es uno solo. */
    private Optional<String> cifDelNombre(mt_Tarea tarea) {
        List<String> cifs = delMismoNombre(tarea).stream().map(f -> (String) f[1]).filter(Objects::nonNull).distinct().toList();
        return cifs.size() == 1 ? Optional.of(cifs.get(0)) : Optional.empty();
    }

    /** Id y CIF (nulo si no tiene) de las demás tareas de un potencial que se llame como el de esa. */
    private List<Object[]> delMismoNombre(mt_Tarea tarea) {
        String nombre = tarea.getClientePotencialNombre().strip();
        if (nombre.isEmpty() || tarea.getClienteRelacionado() != null) {
            return List.of();
        }
        return potenciales.delMismoNombre(nombre, tarea.getId());
    }

    /** La repetición de una tarea es del mismo potencial. */
    public void copiar(Long origen, Long destino) {
        potenciales.findById(origen).ifPresent(p -> potenciales.save(new mt_TareaPotencial(destino, p.getCif())));
    }

    /** El CIF de cada una de esas tareas que lo tenga. */
    public Map<Long, String> cifs(Collection<Long> tareas) {
        if (tareas.isEmpty()) {
            return Map.of();
        }
        return potenciales.findAllById(tareas).stream().collect(Collectors.toMap(mt_TareaPotencial::getTareaId, mt_TareaPotencial::getCif));
    }

    /** Por tarea, el potencial identificado al que pertenece. Con un mismo CIF, todas llevan el nombre de la tarea más reciente. */
    public Map<Long, Identidad> identidades() {
        List<Object[]> filas = potenciales.conNombre();
        Map<String, String> nombres = new HashMap<>();
        filas.forEach(f -> nombres.put((String) f[1], (String) f[2]));
        Map<Long, Identidad> porTarea = new HashMap<>();
        filas.forEach(f -> porTarea.put((Long) f[0], new Identidad((String) f[1], nombres.get((String) f[1]))));
        return porTarea;
    }
}
