package api.aura.dto.modulo_tareas;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDate;
import java.util.List;

/** Respuestas de los análisis de tiempo (gráficas). */
public final class AnalisisTiempoDTO {

    private AnalisisTiempoDTO() {
    }

    /** Lo que una persona ha dedicado en el periodo a un tipo de trabajo de un cliente (o a uno sin cliente). */
    @Getter
    @AllArgsConstructor
    public static class Dedicacion {
        private final String categoria;
        private final String tipo;
        /** Null sin cliente o en un cliente potencial. */
        private final Integer clienteId;
        /** Null sin cliente. */
        private final String cliente;
        /** CIF de un cliente potencial identificado; null en el resto. */
        private final String cif;
        private final Integer usuarioId;
        private final String persona;
        private final long segundos;
    }

    @Getter
    @AllArgsConstructor
    public static class PorCategoria {
        private final Long categoriaId;
        private final String nombre;
        private final long segundos;
    }

    @Getter
    @AllArgsConstructor
    public static class TareaVencida {
        private final Long tareaId;
        private final String titulo;
        private final Integer prioridad;
        private final LocalDate vencimiento;
        private final long diasVencida;
        /** Segundos de cronómetro ya dedicados a la tarea (de cualquier trabajador). */
        private final long segundos;
    }

    @Getter
    @AllArgsConstructor
    public static class Vencidas {
        private final List<TareaVencida> pendientes;
        /** Completadas en el rango, a tiempo (o sin fecha de vencimiento). */
        private final long completadasEnPlazo;
        /** Completadas en el rango, después de su vencimiento. */
        private final long completadasTarde;
    }

    @Getter
    @AllArgsConstructor
    public static class TareaEnFranja {
        private final Long tareaId;
        private final String titulo;
        private final long segundos;
    }

    /** Tiempo trabajado entre {@code hora}:00 y {@code hora}:59, con su desglose por tarea. */
    @Getter
    @AllArgsConstructor
    public static class Franja {
        private final int hora;
        private final long segundos;
        private final List<TareaEnFranja> tareas;
    }

    @Getter
    @AllArgsConstructor
    public static class PorDia {
        private final LocalDate fecha;
        private final long segundos;
    }

    @Getter
    @AllArgsConstructor
    public static class PorTrabajador {
        private final Integer usuarioId;
        private final String nombre;
        private final long segundos;
        /** En qué categorías ha empleado ese tiempo, de más a menos. */
        private final List<PorCategoria> categorias;
    }

    @Getter
    @AllArgsConstructor
    public static class Analisis {
        private final Integer usuarioId;
        private final long segundosTotales;
        private final List<PorCategoria> categorias;
        private final Vencidas vencidas;
        /** Las 24 horas del día, aunque no tengan tiempo. */
        private final List<Franja> franjas;
        /** Todos los días del rango, aunque no tengan tiempo. */
        private final List<PorDia> dias;
        /** Tiempo de cada trabajador con actividad en el rango, de más a menos. */
        private final List<PorTrabajador> trabajadores;
        private final List<Dedicacion> dedicacion;
    }

    /** Horas de un trabajador en un cliente, con la parte del ingreso del cliente que le toca por horas trabajadas. */
    @Getter
    @AllArgsConstructor
    public static class ClienteDeTrabajador {
        /** Nulo en la línea de horas sin cliente (proyectos, internas): solo tienen coste. */
        private final Integer clienteId;
        private final String nombre;
        private final long segundos;
        private final double ingresos;
        private final double coste;
        private final long segundosSinCoste;
    }

    @Getter
    @AllArgsConstructor
    public static class TrabajadorRentabilidad {
        private final Integer usuarioId;
        private final String nombre;
        private final long segundos;
        private final double ingresos;
        private final double coste;
        private final long segundosSinCoste;
        /** Sus clientes de más a menos horas; la línea sin cliente, si existe, va la última. */
        private final List<ClienteDeTrabajador> clientes;
        /** Coste real del periodo: su jornada (laborables, sin descontar vacaciones) a su coste por hora; nunca menos que lo cronometrado. */
        private final double costeJornada;
        private final long segundosJornada;
        /** Parte de ese coste que no se imputó a ninguna tarea (jornada sin cronometrar). */
        private final double costeNoImputado;
    }

    @Getter
    @AllArgsConstructor
    public static class RentabilidadTrabajadores {
        private final List<TrabajadorRentabilidad> trabajadores;
        /** Todos los clientes con ingresos u horas en el periodo, de peor a mejor resultado. */
        private final List<ClienteRentabilidad> clientes;
        private final Empresa empresa;
    }

    /** Un cliente: lo que factura en el periodo y lo que cuestan las horas cronometradas en él. */
    @Getter
    @AllArgsConstructor
    public static class ClienteRentabilidad {
        private final Integer clienteId;
        private final String nombre;
        private final long segundos;
        private final double ingresos;
        private final double coste;
        private final long segundosSinCoste;
    }

    /** Total de la empresa: ingresos frente al coste real de la plantilla, con lo que no se llegó a imputar. */
    @Getter
    @AllArgsConstructor
    public static class Empresa {
        private final double ingresos;
        /** Ingresos de clientes en los que nadie cronometró nada. */
        private final double ingresosSinHoras;
        /** Coste real de toda la plantilla con coste por hora asignado. */
        private final double costeJornada;
        private final double costeClientes;
        /** Coste de horas cronometradas sin cliente (internas, proyectos). */
        private final double costeInterno;
        private final double costeNoImputado;
        private final long segundosJornada;
        private final long segundosCronometrados;
        /** Segundos cronometrados por quien no tiene coste por hora: no entran en ningún coste. */
        private final long segundosSinCoste;
        private final List<String> trabajadoresSinCoste;
    }
}
