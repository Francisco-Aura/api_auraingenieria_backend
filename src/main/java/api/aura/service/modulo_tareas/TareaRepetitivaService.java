package api.aura.service.modulo_tareas;

import api.aura.entity.Cliente;
import api.aura.entity.modulo_tareas.mt_Categoria;
import api.aura.entity.modulo_tareas.mt_SubCategoria;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaRepetitiva;
import api.aura.repository.ClienteRepository;
import api.aura.repository.modulo_tareas.mt_CategoriaRepository;
import api.aura.repository.modulo_tareas.mt_ProductoCategoriaRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepetitivaRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Tareas repetitivas de los clientes: cada servicio contratado abre, para su cliente, una tarea por cada subcategoría repetitiva de la
 * categoría de su producto. Son compartidas (sin persona asignada: las ve y las cronometra cualquiera). Se repasa al arrancar, para que
 * un despliegue las deje creadas, y cada minuto, para los servicios contratados después, se guarden desde la pantalla que se guarden.
 * Las categorías internas no dependen de clientes: abren una sola tarea para todos por cada subcategoría repetitiva.
 * Solo con el Workmeter activo.
 */
@Service
@ConditionalOnProperty(name = "workmeter.activo", havingValue = "true")
@RequiredArgsConstructor
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE + 20) // después de los scripts de base de datos, que crean sus tablas
public class TareaRepetitivaService implements ApplicationRunner {

    /** En la constancia, las actividades internas van con este cliente: la columna no admite nulos ni apunta a la tabla de clientes. */
    static final int SIN_CLIENTE = 0;

    private final mt_ProductoCategoriaRepository productos;
    private final mt_TareaRepetitivaRepository creadas;
    private final mt_TareaRepository tareas;
    private final mt_CategoriaRepository categorias;
    private final ClienteRepository clientes;
    private final TiposSubcategoria tipos;
    private final TareaClasificacionService clasificacion;
    private final TareaService tareaService;
    private final PlatformTransactionManager transacciones;

    @Override
    public void run(ApplicationArguments args) {
        try {
            clasificacion.repasar();
        } catch (Exception e) {
            log.error("No se pudo repasar la clasificación de las tareas repetitivas: {}", e.toString());
        }
        tipos.olvidar();
        repasar();
    }

    @Scheduled(fixedDelayString = "${workmeter.repetitivas.cada-ms:60000}", initialDelayString = "${workmeter.repetitivas.cada-ms:60000}")
    public void repasar() {
        try {
            int nuevas = sincronizar();
            if (nuevas > 0) {
                log.info("Tareas repetitivas creadas: {}", nuevas);
            }
        } catch (Exception e) {
            log.error("No se pudieron crear las tareas repetitivas: {}", e.toString());
        }
    }

    /** Crea las que faltan y devuelve cuántas. Se puede repetir sin efecto. Las de un servicio terminado se conservan, con su tiempo. */
    public synchronized int sincronizar() {
        Integer nuevas = new TransactionTemplate(transacciones).execute(s -> crearLasQueFaltan());
        return nuevas == null ? 0 : nuevas;
    }

    private int crearLasQueFaltan() {
        Set<mt_TareaRepetitiva.Clave> hechas = new HashSet<>();
        for (mt_TareaRepetitiva r : creadas.findAll()) {
            hechas.add(new mt_TareaRepetitiva.Clave(r.getClienteId(), r.getCategoriaId(), r.getSubcategoriaId()));
        }
        int nuevas = 0;
        for (Object[] par : productos.clientesConServicio()) {
            Integer clienteId = ((Number) par[0]).intValue();
            Long categoriaId = ((Number) par[1]).longValue();
            mt_Categoria categoria = categorias.findById(categoriaId).filter(c -> Boolean.TRUE.equals(c.getActivo())).orElse(null);
            if (categoria != null && !TareaClasificacionService.esInterna(categoria)) {
                nuevas += abrir(clienteId, categoria, hechas);
            }
        }
        for (mt_Categoria categoria : categorias.findAll()) {
            if (!Boolean.TRUE.equals(categoria.getActivo())) {
                continue;
            }
            if (TareaClasificacionService.esInterna(categoria)) {
                nuevas += abrir(null, categoria, hechas);
            } else {
                // La de «Varios clientes» de cada actividad en tanda: sin cliente, y su tiempo se reparte al parar
                nuevas += abrir(null, categoria, hechas, sub -> TareaClasificacionService.admiteVariosClientes(categoria, sub));
            }
        }
        return nuevas;
    }

    /** Abre las repetitivas que falten de una categoría: para un cliente, o sin cliente si es interna. */
    private int abrir(Integer clienteId, mt_Categoria categoria, Set<mt_TareaRepetitiva.Clave> hechas) {
        return abrir(clienteId, categoria, hechas, sub -> true);
    }

    private int abrir(Integer clienteId, mt_Categoria categoria, Set<mt_TareaRepetitiva.Clave> hechas, Predicate<mt_SubCategoria> cuales) {
        Long categoriaId = categoria.getId();
        Integer constancia = clienteId != null ? clienteId : SIN_CLIENTE;
        List<mt_SubCategoria> repetitivas = categoria.getSubcategorias().stream()
                .filter(sub -> Boolean.TRUE.equals(sub.getActivo()) && tipos.esGeneral(categoriaId, sub.getId()) && cuales.test(sub))
                .toList();
        int nuevas = 0;
        for (mt_SubCategoria sub : repetitivas) {
            if (!hechas.add(new mt_TareaRepetitiva.Clave(constancia, categoriaId, sub.getId()))) {
                continue;
            }
            // Puede que alguien ya la hubiera abierto como compartida: se anota esa en vez de duplicarla
            List<mt_Tarea> existentes = tareas.buscarCompartida(categoriaId, sub.getId(), clienteId);
            Long tareaId = existentes.isEmpty() ? crear(clienteId, categoria, sub).getId() : existentes.get(0).getId();
            nuevas += existentes.isEmpty() ? 1 : 0;
            creadas.save(mt_TareaRepetitiva.builder()
                    .clienteId(constancia).categoriaId(categoriaId).subcategoriaId(sub.getId()).tareaId(tareaId).build());
        }
        return nuevas;
    }

    private mt_Tarea crear(Integer clienteId, mt_Categoria categoria, mt_SubCategoria subcategoria) {
        Cliente cliente = clienteId != null ? clientes.getReferenceById(clienteId) : null;
        String titulo = cliente == null && TareaClasificacionService.admiteVariosClientes(categoria, subcategoria)
                ? subcategoria.getNombre() + " · Varios clientes"
                : TareaActividadService.titulo(subcategoria, cliente);
        return tareaService.crearCompartida(mt_Tarea.builder()
                .titulo(titulo)
                .prioridad(2)
                .notificar(false)
                .enviarCorreo(false)
                .categoria(categoria)
                .subcategoria(subcategoria)
                .clienteRelacionado(cliente)
                .build(), cliente != null ? "Creación automática por un servicio contratado" : "Creación automática: actividad interna");
    }
}
