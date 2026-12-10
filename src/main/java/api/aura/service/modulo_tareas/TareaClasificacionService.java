package api.aura.service.modulo_tareas;

import api.aura.entity.modulo_tareas.mt_Categoria;
import api.aura.entity.modulo_tareas.mt_ProductoCategoria;
import api.aura.entity.modulo_tareas.mt_SubCategoria;
import api.aura.entity.modulo_tareas.mt_TipoTrabajo;
import api.aura.entity.tablas_maestras.TBProductos;
import api.aura.repository.modulo_tareas.mt_CategoriaRepository;
import api.aura.repository.modulo_tareas.mt_ProductoCategoriaRepository;
import api.aura.repository.modulo_tareas.mt_TipoTrabajoRepository;
import api.aura.repository.tablas_maestras.TBProductosRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Qué subcategorías son repetitivas (GENERAL) en cada categoría y qué categoría abre cada producto contratado. Se repasa en cada
 * arranque: lo que en una base faltaba la primera vez (una categoría, una subcategoría o un producto) se anota en cuanto existe, y lo
 * que sigue sin encontrarse se avisa en el registro. Solo añade filas, nunca las quita. Solo con el Workmeter activo.
 */
@Service
@ConditionalOnProperty(name = "workmeter.activo", havingValue = "true")
@RequiredArgsConstructor
@Slf4j
public class TareaClasificacionService {

    /**
     * Subcategorías repetitivas de cada categoría, del Excel «Tareas - Subcategorías». La categoría va por su código o por su nombre y
     * la subcategoría por su código. Lo que no figura es EVENTUAL.
     */
    static final Map<String, List<String>> REPETITIVAS = repetitivas();

    /**
     * Categoría que abre cada producto, por su nombre. Los productos que no están (estudios, legalizaciones, mantenimiento
     * fotovoltaico: Fotovoltaicas no tiene trabajo repetitivo) no crean tareas.
     */
    static final Map<String, String> PRODUCTOS = productosPorCategoria();

    /**
     * Categorías de trabajo interno (reuniones, bancos, formaciones…), por código o nombre: no va por clientes. Cada actividad repetitiva
     * tiene una sola tarea, sin cliente ni persona asignada, para todos.
     */
    static final List<String> INTERNAS = List.of("GEN");

    static boolean esInterna(mt_Categoria categoria) {
        return categoria != null && INTERNAS.stream().anyMatch(i -> igual(categoria.getCodigo(), i) || igual(categoria.getNombre(), i));
    }

    /**
     * Actividades que se despachan en tanda, un cliente detrás de otro: además de la tarea de cada cliente tienen una sin cliente,
     * «Varios clientes», y su tiempo se reparte al parar entre los clientes que se marquen. Categoría y subcategorías, por código.
     */
    static final Map<String, List<String>> VARIOS_CLIENTES = Map.of(
            "GEN", List.of("FAC_CLI"),
            "GE", List.of("FACT", "REV_ALM", "REV_FAC", "REV_INF"),
            "TM", List.of("FACT"));

    static boolean admiteVariosClientes(mt_Categoria categoria, mt_SubCategoria subcategoria) {
        return categoria != null && subcategoria != null && VARIOS_CLIENTES.entrySet().stream()
                .anyMatch(e -> (igual(categoria.getCodigo(), e.getKey()) || igual(categoria.getNombre(), e.getKey()))
                        && e.getValue().stream().anyMatch(codigo -> igual(subcategoria.getCodigo(), codigo)));
    }

    private final mt_CategoriaRepository categorias;
    private final mt_TipoTrabajoRepository tipos;
    private final mt_ProductoCategoriaRepository productoCategoria;
    private final TBProductosRepository productos;

    private static Map<String, List<String>> repetitivas() {
        Map<String, List<String>> m = new LinkedHashMap<>();
        m.put("GEN", List.of("ADM_GEN", "BANCOS", "FAC_PROV", "FAC_CLI", "SERV_LIQ", "TRAB_EMP", "REUNION", "FORM"));
        m.put("GE", List.of("EST_COM", "SWITCH", "EST_POT", "REV_FAC", "REV_INF", "REV_ALM", "LLAM", "TAR_VAR", "FACT"));
        m.put("TM", List.of("CONF_PLAT", "INCID", "LLAM", "TAR_VAR", "FACT"));
        m.put("Marketing", List.of("ANA_DAT", "EDI_POST", "EDI_TRA", "EDI_VID", "EMA_MKT", "GRA_MKT", "GUI_AUR", "GUI_PER",
                "SEO_BLOG", "SEO_OT", "SEO_PG", "SEO_TR", "PRO_MKT", "PLA_MKT", "OVP_MKT"));
        return m;
    }

    private static Map<String, String> productosPorCategoria() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("Gestión energética anual", "GE");
        m.put("Telemedida", "TM");
        m.put("Monitorización", "TM");
        return m;
    }

    /** Anota lo que falte y devuelve los avisos de lo que no se ha encontrado en esta base. Se puede repetir sin efecto. */
    @Transactional
    public List<String> repasar() {
        List<String> avisos = new ArrayList<>();
        List<mt_Categoria> todas = categorias.findAll();
        REPETITIVAS.forEach((clave, codigos) -> {
            List<mt_Categoria> suyas = buscar(todas, clave);
            if (suyas.isEmpty()) {
                avisos.add("No hay ninguna categoría «" + clave + "» (por código o nombre): sus tareas no serán repetitivas");
                return;
            }
            for (mt_Categoria categoria : suyas) {
                List<String> faltan = new ArrayList<>();
                for (String codigo : codigos) {
                    List<mt_SubCategoria> encontradas = categoria.getSubcategorias().stream()
                            .filter(s -> igual(s.getCodigo(), codigo))
                            .toList();
                    if (encontradas.isEmpty()) {
                        faltan.add(codigo);
                    }
                    for (mt_SubCategoria sub : encontradas) {
                        anotarTipo(categoria.getId(), sub.getId());
                    }
                }
                if (!faltan.isEmpty()) {
                    avisos.add("A la categoría «" + categoria.getNombre() + "» le faltan las subcategorías repetitivas " + faltan);
                }
            }
        });
        List<TBProductos> catalogo = productos.findAll();
        PRODUCTOS.forEach((nombre, clave) -> {
            List<TBProductos> suyos = catalogo.stream().filter(p -> igual(p.getNombre(), nombre)).toList();
            if (suyos.isEmpty()) {
                avisos.add("No hay ningún producto «" + nombre + "»: no abrirá tareas repetitivas a sus clientes");
            }
            for (TBProductos producto : suyos) {
                for (mt_Categoria categoria : buscar(todas, clave)) {
                    anotarProducto(producto.getId(), categoria.getId());
                }
            }
        });
        avisos.forEach(a -> log.warn("Tareas repetitivas: {}", a));
        return avisos;
    }

    private void anotarTipo(Long categoriaId, Long subcategoriaId) {
        if (!tipos.existsById(new mt_TipoTrabajo.Clave(categoriaId, subcategoriaId))) {
            tipos.save(mt_TipoTrabajo.builder().categoriaId(categoriaId).subcategoriaId(subcategoriaId).tipo(mt_TipoTrabajo.GENERAL).build());
        }
    }

    private void anotarProducto(Integer productoId, Long categoriaId) {
        if (!productoCategoria.existsById(new mt_ProductoCategoria.Clave(productoId, categoriaId))) {
            productoCategoria.save(new mt_ProductoCategoria(productoId, categoriaId));
        }
    }

    private static List<mt_Categoria> buscar(List<mt_Categoria> todas, String clave) {
        return todas.stream().filter(c -> igual(c.getCodigo(), clave) || igual(c.getNombre(), clave)).toList();
    }

    /** Sin distinguir mayúsculas, acentos ni espacios sobrantes, como compara la base de datos. */
    private static boolean igual(String valor, String buscado) {
        return valor != null && normalizar(valor).equals(normalizar(buscado));
    }

    private static String normalizar(String texto) {
        return Normalizer.normalize(texto, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .trim()
                .replaceAll("\\s+", " ")
                .toLowerCase(Locale.ROOT);
    }
}
