package com.allstore.api.respaldo;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PoliticaRetencionTest {

    private static final LocalDateTime AHORA = LocalDateTime.of(2026, 12, 26, 10, 0);

    @Test
    void guardaTodasLasRecientesYLaUltimaDeCadaMesAnterior() {
        LocalDateTime hoy = AHORA.minusHours(1);
        LocalDateTime haceDiezDias = AHORA.minusDays(10);
        LocalDateTime finDeNoviembre = LocalDateTime.of(2026, 11, 25, 23, 0);
        LocalDateTime noviembre = LocalDateTime.of(2026, 11, 10, 9, 0);
        LocalDateTime octubre = LocalDateTime.of(2026, 10, 31, 9, 0);
        LocalDateTime haceDosAnios = LocalDateTime.of(2024, 12, 31, 9, 0);

        assertThat(PoliticaRetencion.porBorrar(List.of(noviembre, hoy, haceDosAnios, finDeNoviembre, octubre, haceDiezDias), AHORA, 30, 12))
                .containsExactly(noviembre, haceDosAnios);
    }

    @Test
    void laMasRecienteNuncaSeBorraPorViejaQueSea() {
        LocalDateTime unica = AHORA.minusYears(3);
        assertThat(PoliticaRetencion.porBorrar(List.of(unica, unica.minusHours(1)), AHORA, 30, 0)).containsExactly(unica.minusHours(1));
        assertThat(PoliticaRetencion.porBorrar(List.of(), AHORA, 30, 12)).isEmpty();
    }
}
