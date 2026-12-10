package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.ActividadDTO;
import api.aura.dto.modulo_tareas.TareaDTO;
import api.aura.entity.Cliente;
import api.aura.entity.modulo_tareas.mt_Categoria;
import api.aura.entity.modulo_tareas.mt_SubCategoria;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.repository.ClienteRepository;
import api.aura.repository.modulo_tareas.mt_CategoriaRepository;
import api.aura.repository.modulo_tareas.mt_SubCategoriaRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Actividades: el trabajo que ocurre siempre (llamadas, incidencias, dudas de clientes...) no se crea a mano ni se completa. Hay una
 * tarea por categoría, subcategoría y cliente (o sin cliente), compartida por todos: se usa la que haya y, si falta, se crea sola.
 * La medición sigue siendo por tarea y por cliente, y cada tramo de tiempo guarda quién lo hizo.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TareaActividadService {

    private final mt_TareaRepository tareaRepository;
    private final mt_CategoriaRepository categoriaRepository;
    private final mt_SubCategoriaRepository subCategoriaRepository;
    private final ClienteRepository clienteRepository;
    private final TiposSubcategoria tipos;
    private final TareaService tareaService;
    private final PlatformTransactionManager transacciones;

    /** Dos peticiones a la vez de la misma actividad (un doble clic, o dos personas) no la crean dos veces. */
    private final ConcurrentHashMap<String, Object> cerrojos = new ConcurrentHashMap<>();

    /** Las actividades que se pueden arrancar, por categoría: las subcategorías generales (repetitivas) de cada categoría activa. */
    public List<ActividadDTO.PorCategoria> catalogo() {
        return categoriaRepository.findByActivoTrueOrderByNombreAsc().stream()
                .map(c -> new ActividadDTO.PorCategoria(c.getId(), c.getNombre(), c.getCodigo(),
                        c.getSubcategorias().stream()
                                .filter(s -> Boolean.TRUE.equals(s.getActivo()) && tipos.esGeneral(c.getId(), s.getId()))
                                .sorted(java.util.Comparator.comparing(mt_SubCategoria::getNombre))
                                .map(s -> new ActividadDTO.Actividad(s.getId(), s.getNombre(), s.getCodigo()))
                                .toList()))
                .filter(c -> !c.getActividades().isEmpty())
                .toList();
    }

    /**
     * La tarea de esa actividad y cliente (sin cliente si {@code clienteId} es nulo): la que haya o una nueva.
     * No arranca el cronómetro; eso lo hace quien llama. Sin transacción propia: la tarea nueva se confirma antes de soltar el cerrojo,
     * y quien llega después la encuentra.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public TareaDTO obtener(Integer usuarioId, Long categoriaId, Long subcategoriaId, Integer clienteId) {
        if (categoriaId == null || subcategoriaId == null) {
            throw new IllegalArgumentException("La categoría y la subcategoría de la actividad son obligatorias");
        }
        String titulo = new TransactionTemplate(transacciones).execute(s -> validar(categoriaId, subcategoriaId, clienteId));

        List<mt_Tarea> compartidas = tareaRepository.buscarCompartida(categoriaId, subcategoriaId, clienteId);
        if (!compartidas.isEmpty()) {
            return tareaService.obtenerPorId(compartidas.get(0).getId());
        }

        synchronized (cerrojos.computeIfAbsent(categoriaId + ":" + subcategoriaId + ":" + clienteId, k -> new Object())) {
            // Mientras esperaba el turno puede haberla creado otra persona
            compartidas = tareaRepository.buscarCompartida(categoriaId, subcategoriaId, clienteId);
            if (!compartidas.isEmpty()) {
                return tareaService.obtenerPorId(compartidas.get(0).getId());
            }
            // La propia que quedara de antes, si aún tiene persona asignada
            List<mt_Tarea> existentes = tareaRepository.buscarActividad(usuarioId, categoriaId, subcategoriaId, clienteId);
            if (!existentes.isEmpty()) {
                return tareaService.obtenerPorId(existentes.get(0).getId());
            }
            TareaDTO dto = new TareaDTO();
            dto.setTitulo(titulo);
            dto.setUsuarioAsignadoId(usuarioId);
            dto.setUsuarioCreadorId(usuarioId);
            dto.setUsuarioAccionId(usuarioId);
            dto.setCategoriaId(categoriaId);
            dto.setSubcategoriaId(subcategoriaId);
            dto.setClienteRelacionadoId(clienteId);
            return tareaService.crear(dto);
        }
    }

    /**
     * La tarea compartida de esa actividad y cliente, creándola sin persona asignada si falta: el trabajo continuo es de todos.
     * No arranca el cronómetro.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Long obtenerCompartida(Long categoriaId, Long subcategoriaId, Integer clienteId) {
        String titulo = new TransactionTemplate(transacciones).execute(s -> validar(categoriaId, subcategoriaId, clienteId));
        synchronized (cerrojos.computeIfAbsent(categoriaId + ":" + subcategoriaId + ":" + clienteId, k -> new Object())) {
            List<mt_Tarea> compartidas = tareaRepository.buscarCompartida(categoriaId, subcategoriaId, clienteId);
            if (!compartidas.isEmpty()) {
                return compartidas.get(0).getId();
            }
            return new TransactionTemplate(transacciones).execute(s -> tareaService.crearCompartida(mt_Tarea.builder()
                    .titulo(titulo)
                    .prioridad(2)
                    .notificar(false)
                    .enviarCorreo(false)
                    .categoria(categoriaRepository.getReferenceById(categoriaId))
                    .subcategoria(subCategoriaRepository.getReferenceById(subcategoriaId))
                    .clienteRelacionado(clienteRepository.getReferenceById(clienteId))
                    .build(), "Creación automática al repartir tiempo entre clientes").getId());
        }
    }

    /** Comprueba que la actividad existe y es persistente, y devuelve el título de la tarea que le toca. */
    private String validar(Long categoriaId, Long subcategoriaId, Integer clienteId) {
        mt_Categoria categoria = categoriaRepository.findById(categoriaId).orElseThrow(() -> new IllegalArgumentException("Categoría no encontrada"));
        mt_SubCategoria subcategoria = subCategoriaRepository.findById(subcategoriaId)
                .orElseThrow(() -> new IllegalArgumentException("Subcategoría no encontrada"));
        if (!tipos.esGeneral(categoriaId, subcategoriaId)) {
            throw new IllegalArgumentException("«" + subcategoria.getNombre() + "» en «" + categoria.getNombre()
                    + "» no es una actividad: es un trabajo específico, con principio y fin");
        }
        if (subcategoria.getCategorias() != null && subcategoria.getCategorias().stream().noneMatch(c -> c.getId().equals(categoriaId))) {
            throw new IllegalArgumentException("La subcategoría no pertenece a la categoría seleccionada");
        }
        Cliente cliente = null;
        if (clienteId != null) {
            cliente = clienteRepository.findById(clienteId).orElseThrow(() -> new IllegalArgumentException("Cliente inexistente"));
        }
        return titulo(subcategoria, cliente);
    }

    /** «Llamadas telefónicas · Cliente» o «Llamadas telefónicas · General» sin cliente. */
    static String titulo(mt_SubCategoria subcategoria, Cliente cliente) {
        String t = subcategoria.getNombre() + " · " + (cliente != null ? cliente.getNombre() : "General");
        return t.length() > 200 ? t.substring(0, 200) : t;
    }
}
