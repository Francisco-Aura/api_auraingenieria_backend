package api.aura.service.modulo_tareas;

import api.aura.dto.modulo_tareas.AnalisisTiempoDTO;
import api.aura.dto.modulo_tareas.TareaDTO;
import api.aura.dto.modulo_tareas.TiempoDTO;
import api.aura.entity.Cliente;
import api.aura.entity.Usuario;
import api.aura.entity.modulo_tareas.mt_TareaEstado;
import api.aura.entity.modulo_tareas.mt_TareaTramo;
import api.aura.repository.ClienteRepository;
import api.aura.repository.UsuarioRepository;
import api.aura.repository.modulo_tareas.mt_TareaEstadoRepository;
import api.aura.repository.modulo_tareas.mt_TareaRepository;
import api.aura.repository.modulo_tareas.mt_TareaTramoRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** El CIF de los clientes potenciales y el tiempo que se junta con él, con la base de datos de pruebas. */
@SpringBootTest(properties = {"workmeter.activo=true", "workmeter.repetitivas.cada-ms=3600000"})
class TareaPotencialIntegracionTest {

    @Autowired private TareaService tareas;
    @Autowired private TareaTiempoService tiempo;
    @Autowired private TareaTiempoAnalisisService analisis;
    @Autowired private ClienteRepository clientes;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private mt_TareaEstadoRepository estados;
    @Autowired private mt_TareaRepository tareasRepo;
    @Autowired private mt_TareaTramoRepository tramos;
    @Autowired private JdbcTemplate jdbc;

    private Usuario ana;
    private mt_TareaEstado pendiente;
    private Cliente registrado;
    private final List<Long> creadas = new ArrayList<>();

    @BeforeEach
    void preparar() {
        ana = usuarios.save(Usuario.builder().nombre("POT Ana").nivelAcceso(3).build());
        pendiente = estados.save(mt_TareaEstado.builder().nombre("POT Pendiente").orden(-95).cuentaTiempo(false).esBloqueo(false).estadoFinal(false).build());
        registrado = clientes.save(Cliente.builder().nombre("POT Registrado").cif("B-99.887.766").build());
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM modulotareas_tramos_tiempo WHERE usuario_id = ?", ana.getId());
        for (Long id : creadas) {
            for (String tabla : new String[]{"modulotareas_notificaciones", "modulotareas_tarea_historial", "modulotareas_tarea_potencial"}) {
                jdbc.update("DELETE FROM " + tabla + " WHERE tarea_id = ?", id);
            }
            jdbc.update("DELETE FROM modulotareas_tareas WHERE id = ?", id);
        }
        clientes.delete(registrado);
        usuarios.delete(ana);
        estados.delete(pendiente);
    }

    private static TareaDTO potencial(String nombre, String cif, Integer creador) {
        TareaDTO dto = new TareaDTO();
        dto.setTitulo("POT Oferta");
        dto.setClientePotencialNombre(nombre);
        dto.setClientePotencialCif(cif);
        dto.setUsuarioCreadorId(creador);
        return dto;
    }

    private TareaDTO crear(String nombre, String cif) {
        TareaDTO creada = tareas.crear(potencial(nombre, cif, ana.getId()));
        creadas.add(creada.getId());
        return creada;
    }

    @Test
    void el_cif_se_guarda_normalizado_y_solo_se_pierde_si_deja_de_valer() {
        TareaDTO t = crear("POT Acme", "b-12.345 674");
        assertThat(t.getClientePotencialCif()).isEqualTo("B12345674");

        // Quien guarda sin mandarlo no lo borra
        assertThat(tareas.actualizar(t.getId(), potencial("POT Acme", null, ana.getId())).getClientePotencialCif()).isEqualTo("B12345674");
        // Con otro nombre y sin CIF, ya no se sabe que sea el mismo
        assertThat(tareas.actualizar(t.getId(), potencial("POT Otra", null, ana.getId())).getClientePotencialCif()).isNull();

        tareas.actualizar(t.getId(), potencial("POT Otra", "A58818501", ana.getId()));
        TareaDTO aRegistrado = potencial(null, null, ana.getId());
        aRegistrado.setClienteRelacionadoId(registrado.getId());
        assertThat(tareas.actualizar(t.getId(), aRegistrado).getClientePotencialCif()).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM modulotareas_tarea_potencial WHERE tarea_id = ?", Integer.class, t.getId())).isZero();
    }

    @Test
    void no_se_admite_un_cif_mal_escrito_ni_el_de_un_cliente_registrado() {
        long antes = tareasRepo.count();
        assertThatThrownBy(() -> tareas.crear(potencial("POT Mal", "123", ana.getId()))).hasMessageContaining("no es válido");
        assertThatThrownBy(() -> tareas.crear(potencial("POT Copia", "b99887766", ana.getId()))).hasMessageContaining("«POT Registrado»");
        assertThat(tareasRepo.count()).as("la tarea rechazada no se queda a medias").isEqualTo(antes);
    }

    @Test
    void con_el_mismo_cif_el_tiempo_se_junta_aunque_el_nombre_se_escriba_distinto() {
        Long primera = crear("POT acme", "B12345674").getId();
        Long segunda = crear("POT Acme S.L.", "B-12345674").getId();
        LocalDateTime hoy = LocalDate.now().atStartOfDay();
        tramo(primera, hoy.minusDays(1), 10);
        tramo(segunda, hoy.minusDays(1).plusHours(1), 20);

        List<AnalisisTiempoDTO.Dedicacion> dedicacion = analisis.analizar(ana.getId(), LocalDate.now().minusDays(1), LocalDate.now()).getDedicacion();
        assertThat(dedicacion).singleElement().satisfies(d -> {
            assertThat(d.getCliente()).isEqualTo("POT Acme S.L.");
            assertThat(d.getCif()).isEqualTo("B12345674");
            assertThat(d.getClienteId()).isNull();
            assertThat(d.getSegundos()).isEqualTo(1800L);
        });
        assertThat(tiempo.clientesPorMes(YearMonth.from(LocalDate.now()), 2))
                .filteredOn(f -> "B12345674".equals(f.getCif()))
                .extracting(TiempoDTO.ClientePorMes::getCliente).containsOnly("POT Acme S.L.");
    }

    @Test
    void el_cif_pasa_a_las_demas_tareas_del_mismo_potencial_y_se_corrige_en_todas() {
        Long vieja = crear("POT Nave", null).getId();
        Long otraVieja = crear(" pot nave ", null).getId();
        Long ajena = crear("POT Nave Sur", null).getId();

        Long conCif = crear("POT Nave", "B12345674").getId();
        assertThat(cif(vieja)).isEqualTo("B12345674");
        assertThat(cif(otraVieja)).isEqualTo("B12345674");
        assertThat(cif(ajena)).as("otro nombre, otro potencial").isNull();

        // Una nueva sin CIF (la que no lo manda) ya nace con el de su potencial
        assertThat(crear("POT Nave", null).getClientePotencialCif()).isEqualTo("B12345674");

        // Corregirlo en una lo corrige en todas
        tareas.actualizar(vieja, potencial("POT Nave", "A58818501", ana.getId()));
        assertThat(List.of(cif(conCif), cif(otraVieja))).containsOnly("A58818501");
    }

    @Test
    void si_dos_potenciales_se_llaman_igual_no_se_adivina_de_cual_es_cada_tarea() {
        Long primero = crear("POT Sol", "B12345674").getId();
        Long segundo = crear("POT Sol Sur", "A58818501").getId();
        tareas.actualizar(segundo, potencial("POT Sol", "A58818501", ana.getId()));
        assertThat(cif(primero)).as("cada una conserva el suyo").isEqualTo("B12345674");

        assertThat(crear("POT Sol", null).getClientePotencialCif()).isNull();
        Long sin = creadas.get(creadas.size() - 1);
        tareas.actualizar(primero, potencial("POT Sol", "B12345674", ana.getId()));
        assertThat(cif(sin)).isNull();
    }

    private String cif(Long tareaId) {
        return jdbc.queryForList("SELECT cif FROM modulotareas_tarea_potencial WHERE tarea_id = ?", String.class, tareaId).stream().findFirst().orElse(null);
    }

    private void tramo(Long tareaId, LocalDateTime inicio, int minutos) {
        tramos.save(mt_TareaTramo.builder().tarea(tareasRepo.getReferenceById(tareaId)).usuario(ana).inicio(inicio).fin(inicio.plusMinutes(minutos)).build());
    }
}
