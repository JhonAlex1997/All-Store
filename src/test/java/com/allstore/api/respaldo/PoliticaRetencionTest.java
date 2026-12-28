package com.allstore.api.respaldo;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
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

        assertThat(PoliticaRetencion.porBorrar(List.of(noviembre, hoy, haceDosAnios, finDeNoviembre, octubre, haceDiezDias), AHORA, 3, 30, 12))
                .containsExactly(noviembre, haceDosAnios);
    }

    @Test
    void despuesDeTresDiasQuedaLaUltimaDeCadaDia() {
        LocalDateTime recienteTemprano = AHORA.minusDays(2).withHour(12);
        LocalDateTime recienteTarde = AHORA.minusDays(2).withHour(14);
        LocalDateTime antiguaTemprano = AHORA.minusDays(8).withHour(12);
        LocalDateTime antiguaTarde = AHORA.minusDays(8).withHour(20);

        assertThat(PoliticaRetencion.porBorrar(List.of(antiguaTemprano, recienteTarde, antiguaTarde, recienteTemprano), AHORA, 3, 30, 12))
                .containsExactly(antiguaTemprano);
    }

    /** Dos años de copias cada 2 horas, limpiando después de cada una como hace el servicio. */
    @Test
    void conUnaCopiaCadaDosHorasNoSeAcumulan() {
        List<LocalDateTime> copias = new ArrayList<>();
        for (LocalDateTime t = AHORA.minusYears(2); !t.isAfter(AHORA); t = t.plusHours(2)) {
            copias.add(t);
            copias.removeAll(PoliticaRetencion.porBorrar(copias, t, 3, 30, 12));
        }
        assertThat(copias).hasSizeBetween(70, 80).contains(AHORA);
        assertThat(copias.stream().map(YearMonth::from).distinct()).as("doce meses atrás y el actual").hasSize(13);
    }

    @Test
    void laMasRecienteNuncaSeBorraPorViejaQueSea() {
        LocalDateTime unica = AHORA.minusYears(3);
        assertThat(PoliticaRetencion.porBorrar(List.of(unica, unica.minusHours(1)), AHORA, 3, 30, 0)).containsExactly(unica.minusHours(1));
        assertThat(PoliticaRetencion.porBorrar(List.of(), AHORA, 3, 30, 12)).isEmpty();
    }
}
