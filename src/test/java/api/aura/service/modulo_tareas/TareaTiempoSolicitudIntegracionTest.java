package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.TareaDTO;
import api.aura.dto.modulo_tareas.TiempoSolicitudDTO;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_Notificacion;
import api.aura.entity.modulo_tareas.mt_TareaAjuste;
import api.aura.entity.modulo_tareas.mt_TareaEstado;
import api.aura.entity.modulo_tareas.mt_TareaSolicitud;
import api.aura.entity.modulo_tareas.mt_TareaTramo;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_NotificacionRepository;
import api.aura.repository.modulo_tareas.mt_TareaAjusteRepository;
import api.aura.repository.modulo_tareas.mt_TareaEstadoRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaSolicitudRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Pedir, aprobar, rechazar y retirar cambios del tiempo, con la base de datos de pruebas. */
@SpringBootTest(properties = {"workmeter.activo=true", "workmeter.repetitivas.cada-ms=3600000",
        "workmeter.solicitudes.avisar-nombre=SOL Jefa"})
class TareaTiempoSolicitudIntegracionTest {

    @Autowired private TareaTiempoSolicitudService solicitudes;
    @Autowired private TareaService tareas;
    @Autowired private TareaTiempoAjusteService ajusteService;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private mt_TareaEstadoRepository estados;
    @Autowired private mt_TareaRepository tareasRepo;
    @Autowired private mt_TareaTramoRepository tramos;
    @Autowired private mt_TareaAjusteRepository ajustes;
    @Autowired private mt_TareaSolicitudRepository repositorio;
    @Autowired private mt_NotificacionRepository notificaciones;
    @Autowired private JdbcTemplate jdbc;

    private final LocalDate dia = LocalDate.now().minusDays(2);
    private Usuario ana;
    private Usuario luis;
    private Usuario jefa;
    private Usuario otroJefe;
    private mt_TareaEstado pendiente;
    private Long informe;
    private Long llamadas;
    private Long deLuis;
    private final List<Long> creadas = new ArrayList<>();

    @BeforeEach
    void preparar() {
        ana = usuarios.save(Usuario.builder().nombre("SOL Ana").nivelAcceso(3).build());
        luis = usuarios.save(Usuario.builder().nombre("SOL Luis").nivelAcceso(3).build());
        jefa = usuarios.save(Usuario.builder().nombre("SOL Jefa").nivelAcceso(1).build());
        otroJefe = usuarios.save(Usuario.builder().nombre("SOL Otro jefe").nivelAcceso(1).build());
        pendiente = estados.save(mt_TareaEstado.builder().nombre("SOL Pendiente").orden(-96).cuentaTiempo(false).esBloqueo(false).estadoFinal(false).build());
        informe = tarea("SOL Informe", ana);
        llamadas = tarea("SOL Llamadas", ana);
        deLuis = tarea("SOL De Luis", luis);
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM modulotareas_notificaciones WHERE origen = 'TIEMPO'");
        for (Usuario u : new Usuario[]{ana, luis, jefa}) {
            jdbc.update("DELETE FROM modulotareas_tramos_solicitudes WHERE usuario_id = ?", u.getId());
            jdbc.update("DELETE FROM modulotareas_tramos_ajustes WHERE usuario_id = ?", u.getId());
            jdbc.update("DELETE FROM modulotareas_tramos_tiempo WHERE usuario_id = ?", u.getId());
        }
        for (Long id : creadas) {
            for (String tabla : new String[]{"modulotareas_notificaciones", "modulotareas_tarea_historial"}) {
                jdbc.update("DELETE FROM " + tabla + " WHERE tarea_id = ?", id);
            }
            jdbc.update("DELETE FROM modulotareas_tareas WHERE id = ?", id);
        }
        usuarios.delete(ana);
        usuarios.delete(luis);
        usuarios.delete(jefa);
        usuarios.delete(otroJefe);
        estados.delete(pendiente);
    }

    private Long tarea(String titulo, Usuario de) {
        TareaDTO dto = new TareaDTO();
        dto.setTitulo(titulo);
        dto.setUsuarioCreadorId(de.getId());
        dto.setUsuarioAsignadoId(de.getId());
        Long id = tareas.crear(dto).getId();
        creadas.add(id);
        return id;
    }

    private mt_TareaTramo tramo(Long tareaId, int desde, int hasta, String cierre) {
        return tramos.save(mt_TareaTramo.builder().tarea(tareasRepo.findById(tareaId).orElseThrow()).usuario(ana)
                .inicio(dia.atTime(desde, 0)).fin(dia.atTime(hasta, 0)).cierre(cierre).build());
    }

    private long segundos(Long tareaId) {
        LocalDateTime ini = dia.atStartOfDay();
        return tramos.solapados(ana.getId(), ini, ini.plusDays(1)).stream()
                .filter(t -> t.getTarea().getId().equals(tareaId))
                .mapToLong(t -> TareaTiempoService.segundosEn(t, ini, ini.plusDays(1), LocalDateTime.now())).sum();
    }

    private TiempoSolicitudDTO.NuevaRequest reparto(int minutos) {
        TiempoSolicitudDTO.NuevaRequest r = new TiempoSolicitudDTO.NuevaRequest();
        r.setTipo(mt_TareaAjuste.REDISTRIBUIR);
        r.setFecha(dia);
        r.setOrigenTareaId(informe);
        r.setDestinoTareaId(llamadas);
        r.setMinutos(minutos);
        r.setMotivo("Era una llamada");
        return r;
    }

    private List<mt_Notificacion> avisos(Usuario de) {
        return notificaciones.findByUsuarioDestino_IdOrderByFechaCreacionDesc(de.getId()).stream()
                .filter(n -> n.getTipo() == mt_Notificacion.TipoNotificacion.TIEMPO).toList();
    }

    @Test
    void un_dia_vacio_indica_el_ultimo_anterior_con_tiempo() {
        assertThat(ajusteService.dia(ana.getId(), dia).getUltimoDiaConTiempo()).isNull();
        tramo(informe, 9, 11, mt_TareaTramo.CIERRE_MANUAL);

        assertThat(ajusteService.dia(ana.getId(), dia.plusDays(1)).getUltimoDiaConTiempo()).isEqualTo(dia);
        // Con tiempo ese día no hace falta, y lo posterior no cuenta
        assertThat(ajusteService.dia(ana.getId(), dia).getUltimoDiaConTiempo()).isNull();
        assertThat(ajusteService.dia(ana.getId(), dia.minusDays(1)).getUltimoDiaConTiempo()).isNull();
    }

    @Test
    void lo_pedido_sobre_un_tramo_se_aprueba_sobre_ese_tramo() {
        mt_TareaTramo temprano = tramo(informe, 9, 10, mt_TareaTramo.CIERRE_MANUAL);
        mt_TareaTramo tarde = tramo(informe, 12, 13, mt_TareaTramo.CIERRE_MANUAL);
        TiempoSolicitudDTO.NuevaRequest r = reparto(60);
        r.setTramoId(temprano.getId());

        TiempoSolicitudDTO.Solicitud pedida = solicitudes.crear(ana.getId(), r);
        assertThat(pedida.getTramoId()).isEqualTo(temprano.getId());
        assertThat(pedida.getInicio()).isEqualTo(dia.atTime(9, 0));
        solicitudes.aprobar(jefa.getId(), pedida.getId());

        assertThat(tramos.findById(temprano.getId()).orElseThrow().getTarea().getId()).isEqualTo(llamadas);
        assertThat(tramos.findById(tarde.getId()).orElseThrow().getTarea().getId()).isEqualTo(informe);
    }

    @Test
    void pedir_no_cambia_el_tiempo_y_avisa_solo_a_quien_lleva_las_solicitudes() {
        tramo(informe, 9, 11, mt_TareaTramo.CIERRE_MANUAL);
        tramo(llamadas, 11, 12, mt_TareaTramo.CIERRE_MANUAL);

        TiempoSolicitudDTO.Solicitud s = solicitudes.crear(ana.getId(), reparto(45));

        assertThat(s.getEstado()).isEqualTo(mt_TareaSolicitud.PENDIENTE);
        assertThat(segundos(informe)).isEqualTo(2 * 3600);
        assertThat(solicitudes.pendientes(ana.getId())).extracting(TiempoSolicitudDTO.Solicitud::getId).containsExactly(s.getId());
        assertThat(solicitudes.pendientes(luis.getId())).isEmpty();
        assertThat(avisos(jefa)).singleElement().satisfies(n -> {
            assertThat(n.getMensaje()).startsWith("SOL Ana pide pasar 45 min de «SOL Informe» a «SOL Llamadas»");
            assertThat(n.getEnlace()).isEqualTo("usuarioId=" + ana.getId() + "&fecha=" + dia);
        });
        assertThat(avisos(ana)).isEmpty();
        // Ser de nivel 1 no basta: ni aviso ni punto rojo
        assertThat(avisos(otroJefe)).isEmpty();
        assertThat(solicitudes.pendientesDeAviso(jefa.getId())).isPositive();
        assertThat(solicitudes.pendientesDeAviso(otroJefe.getId())).isZero();
        assertThat(solicitudes.pendientesDeAviso(ana.getId())).isZero();
    }

    @Test
    void aprobar_aplica_el_cambio_una_sola_vez_y_avisa_al_usuario() {
        tramo(informe, 9, 11, mt_TareaTramo.CIERRE_MANUAL);
        tramo(llamadas, 11, 12, mt_TareaTramo.CIERRE_MANUAL);
        Long id = solicitudes.crear(ana.getId(), reparto(45)).getId();

        solicitudes.aprobar(jefa.getId(), id);

        assertThat(segundos(informe)).isEqualTo(75 * 60);
        assertThat(segundos(llamadas)).isEqualTo(105 * 60);
        assertThat(ajustes.findByUsuarioIdAndDiaOrderByCreadoElDescIdDesc(ana.getId(), dia))
                .singleElement().extracting(mt_TareaAjuste::getAutorId).isEqualTo(jefa.getId());
        assertThat(repositorio.findById(id).orElseThrow().getEstado()).isEqualTo(mt_TareaSolicitud.APROBADA);
        assertThat(avisos(ana)).singleElement().extracting(mt_Notificacion::getMensaje).asString().startsWith("Aprobado: pasar 45 min");
        assertThatThrownBy(() -> solicitudes.aprobar(jefa.getId(), id)).hasMessageContaining("ya está resuelta");
        assertThat(segundos(informe)).isEqualTo(75 * 60);
    }

    @Test
    void si_ya_no_se_puede_aplicar_sigue_pendiente_y_no_cambia_nada() {
        mt_TareaTramo origen = tramo(informe, 9, 11, mt_TareaTramo.CIERRE_MANUAL);
        tramo(llamadas, 11, 12, mt_TareaTramo.CIERRE_MANUAL);
        Long id = solicitudes.crear(ana.getId(), reparto(45)).getId();
        origen.setFin(dia.atTime(9, 10));
        tramos.save(origen);

        assertThatThrownBy(() -> solicitudes.aprobar(jefa.getId(), id)).hasMessageContaining("solo tiene 10 min");

        assertThat(repositorio.findById(id).orElseThrow().getEstado()).isEqualTo(mt_TareaSolicitud.PENDIENTE);
        assertThat(segundos(informe)).isEqualTo(10 * 60);
        assertThat(avisos(ana)).isEmpty();
    }

    @Test
    void rechazar_deja_el_tiempo_igual_y_lleva_la_respuesta() {
        tramo(informe, 9, 11, mt_TareaTramo.CIERRE_MANUAL);
        tramo(llamadas, 11, 12, mt_TareaTramo.CIERRE_MANUAL);
        Long id = solicitudes.crear(ana.getId(), reparto(45)).getId();

        TiempoSolicitudDTO.Solicitud s = solicitudes.rechazar(jefa.getId(), id, "No me cuadra");

        assertThat(s.getEstado()).isEqualTo(mt_TareaSolicitud.RECHAZADA);
        assertThat(s.getResueltaPorNombre()).isEqualTo("SOL Jefa");
        assertThat(segundos(informe)).isEqualTo(2 * 3600);
        assertThat(avisos(ana)).singleElement().extracting(mt_Notificacion::getMensaje).asString()
                .startsWith("Rechazado:").endsWith("No me cuadra");
    }

    @Test
    void anadir_se_pide_en_las_tareas_propias_y_se_aplica_al_aprobar() {
        TiempoSolicitudDTO.NuevaRequest r = new TiempoSolicitudDTO.NuevaRequest();
        r.setTipo(mt_TareaAjuste.ANADIR);
        r.setDestinoTareaId(deLuis);
        r.setInicio(dia.atTime(16, 0));
        r.setFin(dia.atTime(17, 0));
        assertThatThrownBy(() -> solicitudes.crear(ana.getId(), r)).isInstanceOf(SecurityException.class);

        r.setDestinoTareaId(informe);
        Long id = solicitudes.crear(ana.getId(), r).getId();
        assertThat(segundos(informe)).isZero();

        solicitudes.aprobar(jefa.getId(), id);

        assertThat(segundos(informe)).isEqualTo(3600);
    }

    @Test
    void quitar_solo_lo_anadido_y_propio_sin_pedirlo_dos_veces() {
        mt_TareaTramo medido = tramo(informe, 9, 10, mt_TareaTramo.CIERRE_MANUAL);
        mt_TareaTramo anadido = tramo(informe, 10, 11, mt_TareaTramo.CIERRE_ANADIDO);
        TiempoSolicitudDTO.NuevaRequest r = new TiempoSolicitudDTO.NuevaRequest();
        r.setTipo(mt_TareaAjuste.QUITAR_ANADIDO);

        r.setTramoId(medido.getId());
        assertThatThrownBy(() -> solicitudes.crear(ana.getId(), r)).hasMessageContaining("no se borra");
        r.setTramoId(anadido.getId());
        assertThatThrownBy(() -> solicitudes.crear(luis.getId(), r)).isInstanceOf(SecurityException.class);
        Long id = solicitudes.crear(ana.getId(), r).getId();
        assertThatThrownBy(() -> solicitudes.crear(ana.getId(), r)).hasMessageContaining("Ya has pedido");

        solicitudes.aprobar(jefa.getId(), id);

        assertThat(segundos(informe)).isEqualTo(3600);
    }

    @Test
    void solo_retira_quien_la_pidio() {
        tramo(informe, 9, 11, mt_TareaTramo.CIERRE_MANUAL);
        tramo(llamadas, 11, 12, mt_TareaTramo.CIERRE_MANUAL);
        Long id = solicitudes.crear(ana.getId(), reparto(10)).getId();

        assertThatThrownBy(() -> solicitudes.retirar(luis.getId(), id)).isInstanceOf(SecurityException.class);
        solicitudes.retirar(ana.getId(), id);

        assertThat(repositorio.findById(id)).isEmpty();
    }
}
