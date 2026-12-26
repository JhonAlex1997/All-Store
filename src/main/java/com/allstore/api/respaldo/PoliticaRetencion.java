package com.allstore.api.respaldo;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Qué copias se borran para no llenar el disco: se guardan todas las de los últimos días y, de los
 * meses anteriores, la última de cada uno. La más reciente nunca se borra, por vieja que sea.
 */
final class PoliticaRetencion {

    private PoliticaRetencion() {
    }

    static List<LocalDateTime> porBorrar(Collection<LocalDateTime> copias, LocalDateTime ahora, int dias, int meses) {
        List<LocalDateTime> recientesPrimero = copias.stream().sorted((a, b) -> b.compareTo(a)).toList();
        LocalDateTime limiteDias = ahora.minusDays(dias);
        YearMonth primerMes = YearMonth.from(ahora).minusMonths(meses);
        Set<YearMonth> mesesGuardados = new HashSet<>();
        return recientesPrimero.stream().filter(copia -> {
            YearMonth mes = YearMonth.from(copia);
            boolean ultimaDelMes = mesesGuardados.add(mes);
            boolean seGuarda = copia.equals(recientesPrimero.getFirst())
                    || !copia.isBefore(limiteDias)
                    || ultimaDelMes && !mes.isBefore(primerMes);
            return !seGuarda;
        }).toList();
    }
}
