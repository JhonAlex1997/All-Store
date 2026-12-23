package com.allstore.api.facturacion.service;

import java.time.LocalDate;

/**
 * Cambios de la R.S. N.° 000048-2026/SUNAT, que rigen desde el 1 de enero de 2027 (fecha fijada por la
 * R.S. N.° 000143-2026/SUNAT). Hasta esa fecha SUNAT valida con las reglas anteriores, así que cada regla
 * se decide por la fecha del propio documento:
 * <ul>
 *   <li>Resumen diario: gratuitas con los códigos 06/07/08/09 del Catálogo 11 (el 05 se desactiva) y el
 *       nombre del adquirente cuando la boleta lo tiene.</li>
 *   <li>Nota de débito por penalidades: código 13 del Catálogo 10 (antes, 03 "Penalidades / otros conceptos").</li>
 *   <li>Comunicación de baja: 7 días calendario contados desde el día siguiente a la emisión del comprobante,
 *       ya no desde la constancia de recepción (CDR).</li>
 * </ul>
 */
public final class NormasSunat2027 {

    public static final LocalDate VIGENCIA = LocalDate.of(2027, 1, 1);

    private NormasSunat2027() {
    }

    public static boolean rige(LocalDate fecha) {
        return !fecha.isBefore(VIGENCIA);
    }
}
