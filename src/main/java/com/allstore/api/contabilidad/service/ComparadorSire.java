package com.allstore.api.contabilidad.service;

import com.allstore.api.contabilidad.dto.ComparacionSireResponse;
import com.allstore.api.contabilidad.dto.ComparacionSireResponse.Diferencia;
import com.allstore.api.contabilidad.dto.ComparacionSireResponse.TipoDiferencia;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Cruza la propuesta de SUNAT con el registro del sistema, comprobante por comprobante. */
final class ComparadorSire {

    /** Un comprobante del registro del sistema. @param emisor RUC del proveedor en compras; vacío en ventas (siempre es la empresa) */
    record Propio(Long id, String emisor, PropuestaSire.Linea linea) {
    }

    private ComparadorSire() {
    }

    static ComparacionSireResponse comparar(String ticket, List<PropuestaSire.Linea> propuesta, List<Propio> registro, boolean porEmisor) {
        Map<String, PropuestaSire.Linea> deSunat = new LinkedHashMap<>();
        propuesta.forEach(l -> deSunat.put(clave(porEmisor ? l.contraparteDocumento() : "", l), l));

        List<Diferencia> diferencias = new ArrayList<>();
        int coinciden = 0;
        for (Propio propio : registro) {
            PropuestaSire.Linea sistema = propio.linea();
            PropuestaSire.Linea sunat = deSunat.remove(clave(porEmisor ? propio.emisor() : "", sistema));
            if (sunat == null) {
                // Lo dado de baja o rechazado va en 0.00: que SUNAT no lo proponga es lo correcto.
                if (sistema.total().signum() == 0) {
                    coinciden++;
                } else {
                    diferencias.add(diferencia(TipoDiferencia.SOLO_EN_SISTEMA, propio.id(), null, sistema));
                }
            } else if (sunat.total().compareTo(sistema.total()) == 0 && sunat.igv().compareTo(sistema.igv()) == 0) {
                coinciden++;
            } else {
                diferencias.add(diferencia(TipoDiferencia.IMPORTE_DISTINTO, propio.id(), sunat, sistema));
            }
        }
        deSunat.values().forEach(l -> diferencias.add(diferencia(TipoDiferencia.SOLO_EN_SUNAT, null, l, null)));
        return new ComparacionSireResponse(ticket, true, null, propuesta.size(), registro.size(), coinciden,
                suma(propuesta, PropuestaSire.Linea::total), suma(registro, p -> p.linea().total()), diferencias);
    }

    private static Diferencia diferencia(TipoDiferencia tipo, Long id, PropuestaSire.Linea sunat, PropuestaSire.Linea sistema) {
        PropuestaSire.Linea datos = sistema != null ? sistema : sunat;
        return new Diferencia(tipo, id, datos.tipo(), datos.serie(), datos.numero(), datos.fecha(), datos.contraparteDocumento(),
                datos.contraparte(), sunat == null ? null : sunat.igv(), sistema == null ? null : sistema.igv(),
                sunat == null ? null : sunat.total(), sistema == null ? null : sistema.total());
    }

    /** El número se compara sin ceros a la izquierda: el proveedor puede imprimir 00001234 y SUNAT informar 1234. */
    private static String clave(String emisor, PropuestaSire.Linea l) {
        return String.join("|", emisor, l.tipo(), l.serie().toUpperCase(), l.numero().replaceFirst("^0+(?=.)", ""));
    }

    private static <T> BigDecimal suma(List<T> filas, Function<T, BigDecimal> importe) {
        return filas.stream().map(importe).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }
}
