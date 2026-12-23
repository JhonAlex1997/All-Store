package com.allstore.api.facturacion.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** Plazo de la comunicación de baja: R.S. 000048-2026/SUNAT cambia su punto de partida desde el 1/1/2027. */
class PlazoBajaTest {

    @Test
    void en2026SeCuentaDesdeLaConstanciaDeRecepcion() {
        LocalDate emision = LocalDate.of(2026, 12, 10);
        LocalDate cdr = LocalDate.of(2026, 12, 14);

        assertThat(BajaSunatService.limiteBaja(emision, cdr, LocalDate.of(2026, 12, 20))).isEqualTo(LocalDate.of(2026, 12, 21));
    }

    @Test
    void desde2027SeCuentaDesdeLaEmisionAunqueElCdrLlegueDespues() {
        LocalDate emision = LocalDate.of(2027, 1, 3);
        LocalDate cdr = LocalDate.of(2027, 1, 6);

        // Siete días calendario contados desde el día siguiente a la emisión: del 4 al 10 de enero.
        assertThat(BajaSunatService.limiteBaja(emision, cdr, LocalDate.of(2027, 1, 8))).isEqualTo(LocalDate.of(2027, 1, 10));
    }

    @Test
    void unaBajaComunicadaEn2027DeUnaBoletaDeDiciembreTambienUsaLaEmision() {
        LocalDate emision = LocalDate.of(2026, 12, 28);
        LocalDate cdr = LocalDate.of(2026, 12, 30);

        assertThat(BajaSunatService.limiteBaja(emision, cdr, LocalDate.of(2027, 1, 2))).isEqualTo(LocalDate.of(2027, 1, 4));
    }
}
