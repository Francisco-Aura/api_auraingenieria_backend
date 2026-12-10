package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.TiempoDTO;
import api.aura.entity.modulo_tareas.mt_Tarea;
import api.aura.entity.modulo_tareas.mt_TareaTramo;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * «Varios clientes»: las actividades que se despachan en tanda se cronometran sin cliente y, al parar, el tiempo de hoy de esa persona
 * se reparte entre los clientes que marque. El tiempo medido no cambia: cada trozo solo pasa a la tarea de su cliente.
 */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class TareaRepartoClientesService {

    static final int MAX_CLIENTES = 100;

    private final mt_TareaRepository tareaRepository;
    private final mt_TareaTramoRepository tramoRepository;
    private final TareaService tareaService;
    private final TareaActividadService actividades;
    private final TareaTiempoService tiempo;
    private final PlatformTransactionManager transacciones;

    /** Segundos de hoy de la persona en esa tarea que aún no son de ningún cliente (lo que está corriendo no cuenta). */
    public long pendiente(Integer usuarioId, Long tareaId) {
        return transaccion().execute(s -> {
            tareaDeVarios(tareaId);
            return sinRepartir(usuarioId, tareaId).stream().mapToLong(TareaRepartoClientesService::segundos).sum();
        });
    }

    /**
     * Reparte lo pendiente en proporción a los minutos de cada cliente, por orden de reloj: el primero se queda con lo más temprano.
     * El último se lleva lo que quede, así que no se pierde ni un segundo.
     */
    public TiempoDTO.Estado repartir(Integer usuarioId, Long tareaId, List<TiempoDTO.ParteCliente> partes) {
        validar(partes);
        long[] actividad = transaccion().execute(s -> {
            mt_Tarea tarea = tareaDeVarios(tareaId);
            return new long[]{tarea.getCategoria().getId(), tarea.getSubcategoria().getId()};
        });
        // Antes de tocar el tiempo: las tareas de los clientes que falten se confirman cada una por su cuenta
        List<Long> destinos = partes.stream()
                .map(p -> actividades.obtenerCompartida(actividad[0], actividad[1], p.getClienteId()))
                .toList();

        transaccion().executeWithoutResult(s -> {
            tramoRepository.buscarAbiertoBloqueando(usuarioId);
            List<mt_TareaTramo> pendientes = sinRepartir(usuarioId, tareaId);
            long total = pendientes.stream().mapToLong(TareaRepartoClientesService::segundos).sum();
            if (total < partes.size()) {
                throw new IllegalStateException("No queda tiempo de hoy por repartir en esta tarea");
            }
            long pesos = partes.stream().mapToLong(p -> p.getMinutos()).sum();
            int i = 0;
            long quedan = Math.max(1, total * partes.get(0).getMinutos() / pesos);
            for (mt_TareaTramo t : pendientes) {
                // Mientras el cliente actual no necesite todo lo que queda del tramo, se corta por donde acaba su parte
                while (i < partes.size() - 1 && quedan < segundos(t)) {
                    LocalDateTime corte = t.getInicio().plusSeconds(quedan);
                    tramoRepository.save(mt_TareaTramo.builder().tarea(tareaRepository.getReferenceById(destinos.get(i)))
                            .usuario(t.getUsuario()).inicio(t.getInicio()).fin(corte).cierre(mt_TareaTramo.CIERRE_AJUSTE).build());
                    t.setInicio(corte);
                    quedan = Math.max(1, total * partes.get(++i).getMinutos() / pesos);
                }
                long largo = segundos(t);
                t.setTarea(tareaRepository.getReferenceById(destinos.get(i)));
                tramoRepository.save(t);
                quedan -= largo;
                if (quedan <= 0 && i < partes.size() - 1) {
                    quedan = Math.max(1, total * partes.get(++i).getMinutos() / pesos);
                }
            }
        });
        return tiempo.estadoActual(usuarioId);
    }

    private static void validar(List<TiempoDTO.ParteCliente> partes) {
        if (partes == null || partes.isEmpty()) {
            throw new IllegalArgumentException("Marca al menos un cliente");
        }
        if (partes.size() > MAX_CLIENTES) {
            throw new IllegalArgumentException("No se puede repartir entre más de " + MAX_CLIENTES + " clientes");
        }
        Set<Integer> vistos = new HashSet<>();
        for (TiempoDTO.ParteCliente p : partes) {
            if (p == null || p.getClienteId() == null || p.getMinutos() == null || p.getMinutos() < 1 || p.getMinutos() > 24 * 60) {
                throw new IllegalArgumentException("Cada cliente necesita sus minutos");
            }
            if (!vistos.add(p.getClienteId())) {
                throw new IllegalArgumentException("Hay un cliente repetido");
            }
        }
    }

    private mt_Tarea tareaDeVarios(Long tareaId) {
        mt_Tarea tarea = tareaRepository.findById(tareaId).orElseThrow(() -> new IllegalArgumentException("Tarea no encontrada"));
        if (!tareaService.esVariosClientes(tarea)) {
            throw new IllegalArgumentException("El tiempo de esta tarea no se reparte entre clientes");
        }
        return tarea;
    }

    private List<mt_TareaTramo> sinRepartir(Integer usuarioId, Long tareaId) {
        LocalDateTime hoy = LocalDate.now().atStartOfDay();
        return new ArrayList<>(tramoRepository.solapados(usuarioId, hoy, hoy.plusDays(1)).stream()
                .filter(t -> t.getTarea().getId().equals(tareaId) && t.getFin() != null && !t.getInicio().isBefore(hoy))
                .filter(t -> segundos(t) > 0)
                .toList());
    }

    private static long segundos(mt_TareaTramo t) {
        return Duration.between(t.getInicio(), t.getFin()).getSeconds();
    }

    private TransactionTemplate transaccion() {
        return new TransactionTemplate(transacciones);
    }
}
