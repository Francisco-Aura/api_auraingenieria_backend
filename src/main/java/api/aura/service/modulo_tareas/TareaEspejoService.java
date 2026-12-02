package api.aura.service.modulo_tareas;

import api.aura.entity.Cliente;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_Categoria;
import api.aura.entity.modulo_tareas.mt_SubCategoria;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaEstado;
import api.aura.repository.ClienteRepository;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.AdjuntoRepository;
import api.aura.repository.modulo_tareas.mt_CategoriaRepository;
import api.aura.repository.modulo_tareas.mt_ComentarioRepository;
import api.aura.repository.modulo_tareas.mt_SubCategoriaRepository;
import api.aura.repository.modulo_tareas.mt_TareaEstadoRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Las tareas de los proyectos del Planificador dentro de la gestión de tareas. Cada tarea de un proyecto tiene aquí una copia
 * ({@code mt_Tarea} con {@code tareaProyectoId}); el Planificador manda y esta clase deja las copias como él las tiene.
 *
 * <p>{@link #sincronizar} es una reconciliación completa del proyecto y se puede repetir sin efecto: crea las copias que faltan,
 * actualiza lo que cambió y retira las de tareas que ya no existen. La copia se reconoce SOLO por el id de su tarea del proyecto
 * (índice único), nunca por el título, así que no hay duplicados. Quién la hace, la prioridad, los avisos, los comentarios y el
 * cronómetro son de esta pantalla: la sincronización no los toca (la persona asignada y el creador solo se ponen al crearla).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TareaEspejoService {

    /** Cómo está la tarea en el Planificador, en los términos de esta pantalla. */
    public enum Situacion { PENDIENTE, EN_CURSO, BLOQUEADA, HECHA }

    /** Lo que tiene que tener la copia de una tarea del proyecto. {@code finalizacion} solo cuenta si está hecha. */
    public record Datos(String tareaProyectoId, String titulo, String descripcion, LocalDateTime inicio, LocalDateTime vencimiento,
                        Situacion situacion, String motivoBloqueo, LocalDateTime finalizacion, String categoria, String subcategoria,
                        Integer clienteId, String clientePotencial, Integer asignadoId, Integer creadorId) {
    }

    /** Qué ha hecho una sincronización. */
    public record Resultado(int creadas, int actualizadas, int retiradas, int conservadas) {
    }

    static final int TITULO_MAX = 200;
    static final int CLIENTE_POTENCIAL_MAX = 200;
    static final String MOTIVO_SIN_DATOS = "Bloqueada en el Planificador";

    private final mt_TareaRepository tareas;
    private final mt_TareaEstadoRepository estados;
    private final mt_CategoriaRepository categorias;
    private final mt_SubCategoriaRepository subcategorias;
    private final UsuarioRepository usuarios;
    private final ClienteRepository clientes;
    private final mt_TareaTramoRepository tramos;
    private final mt_ComentarioRepository comentarios;
    private final AdjuntoRepository adjuntos;
    private final TareaService tareaService;

    /** Lo que se consulta varias veces en una sincronización, para preguntarlo a la base de datos una sola vez. */
    private static final class Consultas {
        List<mt_TareaEstado> estados;
        final Map<String, Optional<mt_Categoria>> categorias = new HashMap<>();
        final Map<String, Optional<mt_SubCategoria>> subcategorias = new HashMap<>();
        final Map<Integer, Optional<Cliente>> clientes = new HashMap<>();
        final Map<Integer, Optional<Usuario>> usuarios = new HashMap<>();
    }

    /**
     * Deja las copias del proyecto como dicen {@code deseadas} (una por tarea del proyecto; vacío si el proyecto o sus tareas ya
     * no existen). {@code proyectoNombre} es el del proyecto.
     */
    @Transactional
    public Resultado sincronizar(String proyectoId, String proyectoNombre, List<Datos> deseadas) {
        Map<String, mt_Tarea> copias = new LinkedHashMap<>();
        for (mt_Tarea t : tareas.findByProyectoId(proyectoId)) {
            if (t.getTareaProyectoId() != null) {
                copias.put(t.getTareaProyectoId(), t);
            }
        }
        Consultas consultas = new Consultas();
        Set<String> vigentes = new HashSet<>();
        int creadas = 0;
        int actualizadas = 0;
        for (Datos d : deseadas) {
            if (!vigentes.add(d.tareaProyectoId())) {
                continue;
            }
            mt_Tarea copia = copias.get(d.tareaProyectoId());
            if (copia == null) {
                crear(proyectoId, proyectoNombre, d, consultas);
                creadas++;
            } else if (actualizar(copia, proyectoNombre, d, consultas)) {
                actualizadas++;
            }
        }
        int retiradas = 0;
        int conservadas = 0;
        for (mt_Tarea copia : copias.values()) {
            if (vigentes.contains(copia.getTareaProyectoId())) {
                continue;
            }
            if (retirar(copia)) {
                retiradas++;
            } else {
                conservadas++;
            }
        }
        return new Resultado(creadas, actualizadas, retiradas, conservadas);
    }

    // ------------------------------------------------------------------ alta y cambio

    private void crear(String proyectoId, String proyectoNombre, Datos d, Consultas c) {
        mt_Tarea t = mt_Tarea.builder()
                .prioridad(2)
                .notificar(false)
                .enviarCorreo(false)
                .proyectoId(proyectoId)
                .tareaProyectoId(d.tareaProyectoId())
                .usuarioAsignado(usuario(d.asignadoId(), c))
                .usuarioCreador(usuario(d.creadorId(), c))
                .build();
        aplicarCampos(t, proyectoNombre, d, c);
        t = tareaService.crearDeProyecto(t);
        aplicarEstado(t, d, c);
    }

    /** Devuelve si cambió algo. */
    private boolean actualizar(mt_Tarea t, String proyectoNombre, Datos d, Consultas c) {
        boolean cambio = aplicarCampos(t, proyectoNombre, d, c);
        if (aplicarEstado(t, d, c)) {
            cambio = true;
        }
        if (cambio) {
            tareas.save(t);
        }
        return cambio;
    }

    /** Título, descripción, fechas, proyecto, categoría y cliente: lo que manda el Planificador. */
    private boolean aplicarCampos(mt_Tarea t, String proyectoNombre, Datos d, Consultas c) {
        boolean cambio = false;
        cambio |= poner(t.getTitulo(), recortar(d.titulo(), TITULO_MAX), t::setTitulo);
        cambio |= poner(t.getDescripcion(), d.descripcion(), t::setDescripcion);
        cambio |= poner(t.getFechaInicio(), d.inicio(), t::setFechaInicio);
        if (poner(t.getFechaVencimiento(), d.vencimiento(), t::setFechaVencimiento)) {
            t.setNotificadoProximoVencimiento(false);
            cambio = true;
        }
        cambio |= poner(t.getProyectoNombre(), proyectoNombre, t::setProyectoNombre);

        mt_Categoria categoria = d.categoria() == null ? null : c.categorias.computeIfAbsent(d.categoria(), categorias::findByCodigoAndActivoTrue).orElse(null);
        mt_SubCategoria subcategoria = categoria == null || d.subcategoria() == null ? null
                : c.subcategorias.computeIfAbsent(d.subcategoria(), subcategorias::findByCodigoAndActivoTrue)
                        .filter(s -> s.getCategorias() != null && s.getCategorias().stream().anyMatch(x -> Objects.equals(x.getId(), categoria.getId())))
                        .orElse(null);
        if (!Objects.equals(idDe(t.getCategoria()), idDe(categoria))) {
            t.setCategoria(categoria);
            cambio = true;
        }
        if (!Objects.equals(idDe(t.getSubcategoria()), idDe(subcategoria))) {
            t.setSubcategoria(subcategoria);
            cambio = true;
        }

        Cliente cliente = d.clienteId() == null ? null : c.clientes.computeIfAbsent(d.clienteId(), clientes::findById).orElse(null);
        String potencial = cliente != null || d.clientePotencial() == null || d.clientePotencial().isBlank() ? null
                : recortar(d.clientePotencial().strip(), CLIENTE_POTENCIAL_MAX);
        if (!Objects.equals(idDe(t.getClienteRelacionado()), idDe(cliente))) {
            t.setClienteRelacionado(cliente);
            cambio = true;
        }
        cambio |= poner(t.getClientePotencialNombre(), potencial, t::setClientePotencialNombre);
        return cambio;
    }

    /** Pone a la copia en el estado que tiene la tarea del proyecto. Sin estado equivalente configurado, la deja como está. */
    private boolean aplicarEstado(mt_Tarea t, Datos d, Consultas c) {
        mt_TareaEstado destino = estadoPara(d.situacion(), c);
        boolean cambio = false;
        if (destino == null) {
            log.warn("No hay un estado para {}: la tarea {} se queda como está", d.situacion(), t.getId());
        } else if (t.getEstado() == null || !Objects.equals(t.getEstado().getId(), destino.getId())) {
            tareaService.cambiarEstadoDeProyecto(t, destino, d.situacion() == Situacion.BLOQUEADA ? motivo(d) : null);
            cambio = true;
        }
        // La fecha en que se terminó en el Planificador, si no es la de hoy (p. ej. al rellenar proyectos ya terminados)
        if (d.situacion() == Situacion.HECHA && d.finalizacion() != null && t.getFechaFinalizacion() != null
                && !t.getFechaFinalizacion().toLocalDate().equals(d.finalizacion().toLocalDate())) {
            t.setFechaFinalizacion(d.finalizacion());
            cambio = true;
        }
        return cambio;
    }

    private static String motivo(Datos d) {
        String motivo = d.motivoBloqueo() == null || d.motivoBloqueo().isBlank() ? MOTIVO_SIN_DATOS : d.motivoBloqueo().strip();
        return recortar(motivo, TareaService.MOTIVO_BLOQUEO_MAX);
    }

    private mt_TareaEstado estadoPara(Situacion situacion, Consultas c) {
        if (c.estados == null) {
            c.estados = estados.findAllByOrderByOrdenAsc();
        }
        return c.estados.stream().filter(e -> coincide(e, situacion)).findFirst().orElse(null);
    }

    /** Por lo que hace cada estado, no por su nombre: así se pueden renombrar. */
    private static boolean coincide(mt_TareaEstado e, Situacion situacion) {
        boolean fin = Boolean.TRUE.equals(e.getEstadoFinal());
        boolean bloqueo = Boolean.TRUE.equals(e.getEsBloqueo());
        boolean cuentaTiempo = Boolean.TRUE.equals(e.getCuentaTiempo());
        return switch (situacion) {
            case PENDIENTE -> !fin && !bloqueo && !cuentaTiempo;
            case EN_CURSO -> !fin && !bloqueo && cuentaTiempo;
            case BLOQUEADA -> !fin && bloqueo;
            case HECHA -> fin;
        };
    }

    // ------------------------------------------------------------------ retirada

    /**
     * La tarea del proyecto ya no existe. Si la copia tiene tiempo cronometrado, comentarios o archivos se conserva como tarea normal
     * (sigue siendo del proyecto, pero ya sin enlace): así no se pierde lo registrado. Si no, se elimina. Devuelve si se eliminó.
     */
    private boolean retirar(mt_Tarea copia) {
        Long id = copia.getId();
        if (tramos.existsByTarea_Id(id) || comentarios.existsByTarea_Id(id) || adjuntos.existsByTarea_Id(id)) {
            copia.setTareaProyectoId(null);
            tareas.save(copia);
            return false;
        }
        tareaService.eliminarDeProyecto(id);
        return true;
    }

    // ------------------------------------------------------------------ auxiliares

    private Usuario usuario(Integer id, Consultas c) {
        return id == null ? null : c.usuarios.computeIfAbsent(id, usuarios::findById).orElse(null);
    }

    private static <T> boolean poner(T actual, T nuevo, Consumer<T> asignar) {
        if (Objects.equals(actual, nuevo)) {
            return false;
        }
        asignar.accept(nuevo);
        return true;
    }

    private static Long idDe(mt_Categoria c) {
        return c == null ? null : c.getId();
    }

    private static Long idDe(mt_SubCategoria s) {
        return s == null ? null : s.getId();
    }

    private static Integer idDe(Cliente c) {
        return c == null ? null : c.getId();
    }

    static String recortar(String texto, int maximo) {
        if (texto == null || texto.length() <= maximo) {
            return texto;
        }
        return texto.substring(0, maximo - 1).stripTrailing() + "…";
    }
}
