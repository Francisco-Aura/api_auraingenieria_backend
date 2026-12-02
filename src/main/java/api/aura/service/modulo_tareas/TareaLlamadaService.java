package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.TareaDTO;
import api.aura.dto.modulo_tareas.TiempoDTO;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_Categoria;
import api.aura.entity.modulo_tareas.mt_SubCategoria;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaTramo;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_CategoriaRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * El botón de teléfono: una llamada interrumpe lo que se hacía. Al pulsarlo se pausa la tarea y corre la actividad de llamadas (la de la
 * categoría de lo que se hacía, o la primera que tenga llamadas generales); el cliente se indica después, si se quiere, y todo el tiempo de
 * la llamada pasa a la actividad de ese cliente. Al colgar se vuelve solo a la tarea anterior.
 */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class TareaLlamadaService {

    /** Código de la subcategoría «Llamadas Telefónicas». */
    static final String CODIGO_LLAMADAS = "LLAM";

    /** Lo más que puede durar una llamada registrada a posteriori. */
    static final int MAX_MINUTOS_LLAMADA = 120;

    private final UsuarioRepository usuarioRepository;
    private final mt_TareaTramoRepository tramoRepository;
    private final mt_TareaRepository tareaRepository;
    private final mt_CategoriaRepository categoriaRepository;
    private final TiposSubcategoria tipos;
    private final TareaActividadService actividades;
    private final TareaTiempoService tiempo;
    private final PlatformTransactionManager transacciones;

    /** Pausa lo que se hacía y empieza la llamada, sin cliente. Si ya hay una llamada en curso no hace nada. */
    public TiempoDTO.Estado iniciar(Integer usuarioId) {
        return iniciar(usuarioId, null);
    }

    /** Como {@link #iniciar(Integer)}, con la llamada empezada en {@code instante} (el widget la envía si estaba sin conexión). */
    public TiempoDTO.Estado iniciar(Integer usuarioId, Instant instante) {
        if (llamadaEnCurso(usuarioId) != null) {
            return tiempo.estadoActual(usuarioId);
        }
        TareaDTO tarea = tareaDeLlamada(usuarioId, null);
        return tiempo.iniciar(tarea.getId(), usuarioId, instante);
    }

    /**
     * La tarea de llamadas de la persona para ese cliente (sin cliente si es nulo), sin arrancar el cronómetro: la categoría es la de lo
     * último que hacía. Sirve para asignar a una llamada el tiempo de una inactividad.
     */
    public TareaDTO tareaDeLlamada(Integer usuarioId, Integer clienteId) {
        long[] par = parDeLlamadas(usuarioId);
        return actividades.obtener(usuarioId, par[0], par[1], clienteId);
    }

    /**
     * Indica de qué cliente era la última llamada, ya colgada (sin cliente si es nulo). Todo su tiempo, desde que empezó, pasa a la
     * actividad de llamadas de ese cliente.
     */
    public TiempoDTO.Estado clienteDeLaUltima(Integer usuarioId, Integer clienteId) {
        Long[] actividad = new Long[2];
        List<Long> tramos = new ArrayList<>();
        new TransactionTemplate(transacciones).executeWithoutResult(s -> {
            List<mt_TareaTramo> recientes = tramoRepository.ultimosCerrados(usuarioId, PageRequest.of(0, 30));
            LocalDateTime siguienteInicio = null;
            for (mt_TareaTramo t : recientes) {
                if (!esLlamada(t.getTarea()) || (siguienteInicio != null && Duration.between(t.getFin(), siguienteInicio).abs().getSeconds() > 60)) {
                    break;
                }
                if (actividad[0] == null) {
                    actividad[0] = t.getTarea().getCategoria().getId();
                    actividad[1] = t.getTarea().getSubcategoria().getId();
                }
                tramos.add(t.getId());
                siguienteInicio = t.getInicio();
            }
        });
        if (tramos.isEmpty()) {
            throw new IllegalStateException("No hay ninguna llamada terminada");
        }
        TareaDTO destino = actividades.obtener(usuarioId, actividad[0], actividad[1], clienteId);
        mt_Tarea tarea = tareaRepository.getReferenceById(destino.getId());
        new TransactionTemplate(transacciones).executeWithoutResult(s -> {
            for (mt_TareaTramo t : tramoRepository.findAllById(tramos)) {
                t.setTarea(tarea);
                tramoRepository.save(t);
            }
        });
        return tiempo.estadoActual(usuarioId);
    }

    /**
     * Registra una llamada que ya pasó y no se llegó a contar: de {@code inicio} a {@code fin}, de ese cliente (sin cliente si es nulo).
     * Lo que estaba registrado en esa franja cede su tiempo a la llamada, así que el total de la persona no se duplica; si en algún
     * tramo no había nada registrado, cuenta también como llamada. Lo que corría sigue corriendo.
     */
    public TiempoDTO.Estado registrar(Integer usuarioId, Instant inicio, Instant fin, Integer clienteId) {
        if (inicio == null || fin == null) {
            throw new IllegalArgumentException("Indica la hora de inicio y la de fin de la llamada");
        }
        ZoneId zona = ZoneId.systemDefault();
        LocalDateTime ahora = LocalDateTime.now();
        LocalDateTime ini = LocalDateTime.ofInstant(inicio, zona);
        LocalDateTime hasta = LocalDateTime.ofInstant(fin, zona);
        if (hasta.isAfter(ahora.plusMinutes(1))) {
            throw new IllegalArgumentException("La llamada no puede acabar en el futuro");
        }
        hasta = hasta.isAfter(ahora) ? ahora : hasta;
        if (!ini.isBefore(hasta)) {
            throw new IllegalArgumentException("La llamada tiene que empezar antes de acabar");
        }
        if (Duration.between(ini, hasta).toMinutes() > MAX_MINUTOS_LLAMADA) {
            throw new IllegalArgumentException("Una llamada no puede durar más de " + (MAX_MINUTOS_LLAMADA / 60) + " horas");
        }
        if (ini.isBefore(ahora.minusHours(24))) {
            throw new IllegalArgumentException("Solo se pueden registrar llamadas de las últimas 24 horas");
        }
        if (llamadaEnCurso(usuarioId) != null) {
            throw new IllegalStateException("Hay una llamada en curso: cuélgala antes de registrar otra");
        }
        TareaDTO destino = tareaDeLlamada(usuarioId, clienteId);
        mt_Tarea tareaLlamada = tareaRepository.getReferenceById(destino.getId());
        LocalDateTime fin2 = hasta;
        new TransactionTemplate(transacciones).executeWithoutResult(s -> {
            Usuario persona = usuarioRepository.getReferenceById(usuarioId);
            tramoRepository.buscarAbiertoBloqueando(usuarioId);
            LocalDateTime cubierto = ini;
            for (mt_TareaTramo t : tramoRepository.solapados(usuarioId, ini, fin2)) {
                LocalDateTime tIni = t.getInicio();
                boolean abierto = t.getFin() == null;
                LocalDateTime tFin = abierto ? null : t.getFin();
                if (tIni.isAfter(cubierto)) {
                    llamadaEn(persona, tareaLlamada, cubierto, tIni);
                }
                LocalDateTime medioIni = tIni.isAfter(ini) ? tIni : ini;
                LocalDateTime medioFin = tFin == null || tFin.isAfter(fin2) ? fin2 : tFin;
                cubierto = medioFin.isAfter(cubierto) ? medioFin : cubierto;
                if (esLlamada(t.getTarea())) {
                    continue;
                }
                mt_Tarea original = t.getTarea();
                String cierreOriginal = t.getCierre();
                if (tIni.isBefore(ini)) {
                    // empezó antes de la llamada: la parte anterior se queda donde estaba
                    t.setFin(ini);
                    t.setCierre(mt_TareaTramo.CIERRE_CAMBIO_TAREA);
                    tramoRepository.saveAndFlush(t);
                    llamadaEn(persona, tareaLlamada, medioIni, medioFin);
                } else {
                    t.setTarea(tareaLlamada);
                    t.setFin(medioFin);
                    t.setCierre(mt_TareaTramo.CIERRE_LLAMADA);
                    tramoRepository.saveAndFlush(t);
                }
                if (abierto || tFin.isAfter(fin2)) {
                    // lo que quedaba después de la llamada sigue siendo de la tarea (y sigue corriendo si corría)
                    tramoRepository.saveAndFlush(mt_TareaTramo.builder().tarea(original).usuario(persona).inicio(fin2)
                            .fin(abierto ? null : tFin).cierre(abierto ? null : cierreOriginal).build());
                }
            }
            if (cubierto.isBefore(fin2)) {
                llamadaEn(persona, tareaLlamada, cubierto, fin2);
            }
        });
        return tiempo.estadoActual(usuarioId);
    }

    private void llamadaEn(Usuario persona, mt_Tarea tarea, LocalDateTime inicio, LocalDateTime fin) {
        if (fin.isAfter(inicio)) {
            tramoRepository.save(mt_TareaTramo.builder().tarea(tarea).usuario(persona).inicio(inicio).fin(fin)
                    .cierre(mt_TareaTramo.CIERRE_LLAMADA).build());
        }
    }

    /** Cuelga: vuelve a la tarea que se hacía antes de la llamada o, si no había ninguna, solo para el cronómetro. */
    public TiempoDTO.Estado colgar(Integer usuarioId) {
        return colgar(usuarioId, null);
    }

    /** Como {@link #colgar(Integer)}, con la llamada colgada en {@code instante} (el widget la envía si estaba sin conexión). */
    public TiempoDTO.Estado colgar(Integer usuarioId, Instant instante) {
        if (llamadaEnCurso(usuarioId) == null) {
            throw new IllegalStateException("No hay ninguna llamada en curso");
        }
        try {
            return tiempo.volver(usuarioId, instante);
        } catch (IllegalStateException sinAnterior) {
            return tiempo.pausar(usuarioId, 0, instante);
        }
    }

    // ---------------------------------------------------------------------------------------------------------------

    /** {categoriaId, subcategoriaId} de la llamada que corre ahora, o null si lo que corre no es una llamada. */
    private long[] llamadaEnCurso(Integer usuarioId) {
        return new TransactionTemplate(transacciones).execute(s -> tramoRepository.buscarAbierto(usuarioId)
                .map(t -> t.getTarea())
                .filter(this::esLlamada)
                .map(t -> new long[]{t.getCategoria().getId(), t.getSubcategoria().getId()})
                .orElse(null));
    }

    private boolean esLlamada(mt_Tarea tarea) {
        return tarea.getCategoria() != null && tarea.getSubcategoria() != null
                && CODIGO_LLAMADAS.equals(tarea.getSubcategoria().getCodigo())
                && tipos.esGeneral(tarea.getCategoria().getId(), tarea.getSubcategoria().getId());
    }

    /** Categoría y subcategoría de las llamadas: la categoría de lo que se hacía si tiene llamadas generales; si no, la primera que las tenga. */
    private long[] parDeLlamadas(Integer usuarioId) {
        long[] par = new TransactionTemplate(transacciones).execute(s -> {
            Long preferida = tramoRepository.buscarAbierto(usuarioId)
                    .map(t -> t.getTarea())
                    .or(() -> tramoRepository.ultimosCerrados(usuarioId, PageRequest.of(0, 1)).stream().findFirst().map(t -> t.getTarea()))
                    .map(t -> t.getCategoria() != null ? t.getCategoria().getId() : null)
                    .orElse(null);
            List<long[]> candidatas = new ArrayList<>();
            for (mt_Categoria c : categoriaRepository.findByActivoTrueOrderByNombreAsc()) {
                for (mt_SubCategoria sub : c.getSubcategorias()) {
                    if (Boolean.TRUE.equals(sub.getActivo()) && CODIGO_LLAMADAS.equals(sub.getCodigo()) && tipos.esGeneral(c.getId(), sub.getId())) {
                        candidatas.add(new long[]{c.getId(), sub.getId()});
                    }
                }
            }
            return candidatas.stream().filter(p -> preferida != null && p[0] == preferida).findFirst()
                    .or(() -> candidatas.stream().findFirst()).orElse(null);
        });
        if (par == null) {
            throw new IllegalStateException("No hay ninguna actividad de llamadas configurada");
        }
        return par;
    }
}
