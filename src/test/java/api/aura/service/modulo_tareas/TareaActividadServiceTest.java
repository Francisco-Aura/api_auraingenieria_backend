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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TareaActividadServiceTest {

    private final mt_TareaRepository tareas = mock(mt_TareaRepository.class);
    private final mt_CategoriaRepository categorias = mock(mt_CategoriaRepository.class);
    private final mt_SubCategoriaRepository subcategorias = mock(mt_SubCategoriaRepository.class);
    private final ClienteRepository clientes = mock(ClienteRepository.class);
    private final TiposSubcategoria tipos = mock(TiposSubcategoria.class);
    private final TareaService tareaService = mock(TareaService.class);
    private final TareaActividadService servicio = new TareaActividadService(tareas, categorias, subcategorias, clientes, tipos,
            tareaService, mock(PlatformTransactionManager.class));

    private mt_Categoria categoria;
    private mt_SubCategoria llamadas;
    private mt_SubCategoria switching;

    @BeforeEach
    void preparar() {
        categoria = mt_Categoria.builder().id(1L).nombre("Gestión Energética").codigo("GE").activo(true).subcategorias(new ArrayList<>()).build();
        llamadas = mt_SubCategoria.builder().id(5L).nombre("Llamadas Telefónicas").codigo("LLAM").activo(true)
                .categorias(new ArrayList<>(List.of(categoria))).build();
        switching = mt_SubCategoria.builder().id(6L).nombre("Switching").codigo("SWITCH").activo(true)
                .categorias(new ArrayList<>(List.of(categoria))).build();
        categoria.getSubcategorias().addAll(List.of(llamadas, switching));
        when(categorias.findById(1L)).thenReturn(Optional.of(categoria));
        when(categorias.findByActivoTrueOrderByNombreAsc()).thenReturn(List.of(categoria));
        when(subcategorias.findById(5L)).thenReturn(Optional.of(llamadas));
        when(subcategorias.findById(6L)).thenReturn(Optional.of(switching));
        when(tipos.esGeneral(1L, 5L)).thenReturn(true);
        when(tareaService.crear(any())).thenAnswer(i -> {
            TareaDTO d = new TareaDTO();
            d.setId(99L);
            d.setTitulo(((TareaDTO) i.getArgument(0)).getTitulo());
            return d;
        });
    }

    @Test
    void el_catalogo_solo_trae_las_subcategorias_persistentes() {
        List<ActividadDTO.PorCategoria> catalogo = servicio.catalogo();

        assertThat(catalogo).hasSize(1);
        assertThat(catalogo.get(0).getActividades()).extracting(ActividadDTO.Actividad::getNombre).containsExactly("Llamadas Telefónicas");
    }

    @Test
    void la_primera_vez_crea_la_tarea_de_la_actividad_con_el_cliente() {
        when(clientes.findById(3)).thenReturn(Optional.of(Cliente.builder().id(3).nombre("Acme").build()));
        when(tareas.buscarActividad(7, 1L, 5L, 3)).thenReturn(List.of());

        TareaDTO tarea = servicio.obtener(7, 1L, 5L, 3);

        assertThat(tarea.getTitulo()).isEqualTo("Llamadas Telefónicas · Acme");
        verify(tareaService).crear(org.mockito.ArgumentMatchers.argThat((TareaDTO d) -> d.getUsuarioAsignadoId() == 7
                && d.getClienteRelacionadoId() == 3 && d.getCategoriaId() == 1L && d.getSubcategoriaId() == 5L
                && d.getFechaVencimiento() == null && d.getRepetir() == null));
    }

    @Test
    void sin_cliente_la_actividad_es_general() {
        when(tareas.buscarActividad(7, 1L, 5L, null)).thenReturn(List.of());

        assertThat(servicio.obtener(7, 1L, 5L, null).getTitulo()).isEqualTo("Llamadas Telefónicas · General");
    }

    @Test
    void si_ya_existe_no_crea_otra() {
        mt_Tarea existente = new mt_Tarea();
        existente.setId(40L);
        when(tareas.buscarActividad(7, 1L, 5L, null)).thenReturn(List.of(existente));
        TareaDTO dto = new TareaDTO();
        dto.setId(40L);
        when(tareaService.obtenerPorId(40L)).thenReturn(dto);

        assertThat(servicio.obtener(7, 1L, 5L, null).getId()).isEqualTo(40L);
        verify(tareaService, never()).crear(any());
    }

    @Test
    void una_subcategoria_que_no_es_persistente_no_es_actividad() {
        assertThatThrownBy(() -> servicio.obtener(7, 1L, 6L, null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no es una actividad");
        verify(tareaService, never()).crear(any());
    }

    @Test
    void una_subcategoria_de_otra_categoria_se_rechaza() {
        llamadas.getCategorias().clear();
        llamadas.getCategorias().add(mt_Categoria.builder().id(2L).nombre("Otra").codigo("OT").activo(true).build());

        assertThatThrownBy(() -> servicio.obtener(7, 1L, 5L, null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no pertenece");
    }
}
