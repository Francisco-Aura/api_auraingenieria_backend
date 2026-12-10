package api.aura.dto.modulo_tareas;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDate;
import java.util.List;

/** Presupuesto anual de horas por cliente y cuota laborable de cada trabajador. */
public final class PresupuestoTiempoDTO {

    private PresupuestoTiempoDTO() {
    }

    /** Cliente y grupo de tareas (Gestión Energética, Telemedida, Fotovoltaicas...) frente a lo que paga por sus servicios. */
    @Getter
    @AllArgsConstructor
    public static class ClienteGrupo {
        private final Integer clienteId;
        private final String nombre;
        private final Long categoriaId;
        private final String grupo;
        /** Tarifa del año: el importe de sus servicios repartido por días y recortado al año. */
        private final double presupuestoAnual;
        /** Parte de esa tarifa ya devengada hasta hoy. */
        private final double devengadoHastaHoy;
        /** Coste de las horas cronometradas en el año con el coste vigente de cada trabajador. */
        private final double consumido;
        private final long segundos;
        /** Segundos de trabajadores sin coste por hora asignado (no entran en el coste). */
        private final long segundosSinCoste;
        /** Coste medio por hora de lo trabajado (o el de la plantilla si todavía no hay horas); null si no hay ninguno. */
        private final Double costeHora;
        /** Horas que cubre la tarifa del año a ese coste por hora. */
        private final Double horasPresupuesto;
        private final Double horasRestantes;
        /** Consumido frente a lo devengado hasta hoy; null si todavía no se ha devengado nada. */
        private final Double porcentaje;
        /** Lo que costará el año entero si se mantiene el ritmo. */
        private final Double proyeccion;
        /** OK, AJUSTADO, EXCEDE o SIN_PRESUPUESTO. */
        private final String estado;
        /** Horas por día laborable que quedan disponibles hasta fin de año, y por semana. */
        private final Double horasDiaSostenible;
        private final Double horasSemanaSostenible;
        /** Media de horas por día laborable transcurrido. */
        private final double horasDiaActual;
    }

    @Getter
    @AllArgsConstructor
    public static class Trabajador {
        private final Integer usuarioId;
        private final String nombre;
        private final long segundosAnio;
        /** Horas laborables (sin fines de semana ni festivos, con la jornada de verano o invierno) hasta hoy y de todo el año. */
        private final double capacidadHastaHoy;
        private final double capacidadAnio;
        /** Horas del año frente a la cuota hasta hoy: solo informativo, sin estado. */
        private final double porcentaje;
        /** Semana y mes en curso, solo con días ya cerrados (hasta ayer): lo registrado, su cuota y la cobertura. */
        private final long segundosSemana;
        private final double cuotaSemana;
        /** null si todavía no hay ningún día cerrado en el periodo. */
        private final Double porcentajeSemana;
        /** POCO, COMPLETO, EXCEDE o SIN_DATOS. */
        private final String estadoSemana;
        private final long segundosMes;
        private final double cuotaMes;
        private final Double porcentajeMes;
        private final String estadoMes;
    }

    @Getter
    @AllArgsConstructor
    public static class Presupuesto {
        private final int anio;
        private final LocalDate hoy;
        private final double horasLaborablesAnio;
        private final double horasLaborablesHastaHoy;
        private final long diasLaborablesRestantes;
        private final List<ClienteGrupo> clientes;
        private final List<Trabajador> trabajadores;
    }
}
