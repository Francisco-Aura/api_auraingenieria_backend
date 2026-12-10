package api.aura.dto.modulo_tareas;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;

/** Respuestas del control de tiempo. */
public final class TiempoDTO {

    private TiempoDTO() {
    }

    /** Estado del cronómetro del usuario. {@code activo}: está corriendo; si no, {@code ultimaTareaId} es la que reanudaría. */
    @Getter
    @AllArgsConstructor
    public static class Estado {
        private final boolean activo;
        private final Long tareaId;
        private final String tareaTitulo;
        private final LocalDateTime inicio;
        /** Segundos del tramo en curso (0 si está en pausa). */
        private final long segundosTramo;
        /** Segundos que lleva el usuario hoy en esa tarea, incluido el tramo en curso. */
        private final long segundosHoyTarea;
        /** Tarea que se reanudaría; null si no hay ninguna anterior o si ya está corriendo. */
        private final Long ultimaTareaId;
        private final String ultimaTareaTitulo;
    }

    /** Parte de un reparto de «Varios clientes»: los minutos son el peso con el que se reparte lo pendiente. */
    @Getter
    @lombok.NoArgsConstructor
    @AllArgsConstructor
    public static class ParteCliente {
        private Integer clienteId;
        private Integer minutos;
    }

    /** Lo que queda por repartir entre clientes. */
    @Getter
    @AllArgsConstructor
    public static class PorRepartir {
        private final long segundos;
    }

    @Getter
    @AllArgsConstructor
    public static class PorTarea {
        private final Long tareaId;
        private final String titulo;
        private final long segundos;
    }

    @Getter
    @AllArgsConstructor
    public static class PorMes {
        /** Año y mes: «2026-12». */
        private final String mes;
        private final long segundos;
    }

    /** Lo que una persona ha dedicado en un mes a una actividad interna (reuniones, bancos…). */
    @Getter
    @AllArgsConstructor
    public static class InternaPorMes {
        private final String actividad;
        private final Integer usuarioId;
        private final String persona;
        /** Año y mes: «2026-12». */
        private final String mes;
        private final long segundos;
    }

    /** Lo que una persona ha dedicado en un mes a un tipo de trabajo de un cliente. */
    @Getter
    @AllArgsConstructor
    public static class ClientePorMes {
        /** Null en un cliente potencial (sin registrar). */
        private final Integer clienteId;
        private final String cliente;
        private final String categoria;
        private final String tipo;
        private final Integer usuarioId;
        private final String persona;
        /** Año y mes: «2026-12». */
        private final String mes;
        private final long segundos;
        /** CIF de un cliente potencial identificado; null en el resto. */
        private final String cif;
    }

    @Getter
    @AllArgsConstructor
    public static class PorDia {
        private final java.time.LocalDate fecha;
        private final long segundos;
    }

    @Getter
    @AllArgsConstructor
    public static class Resumen {
        private final Integer usuarioId;
        private final LocalDateTime desde;
        private final LocalDateTime hasta;
        private final long segundosTotales;
        private final List<PorTarea> tareas;
        /** Segundos por día (solo los días con tiempo), de más antiguo a más reciente. */
        private final List<PorDia> dias;
    }
}
