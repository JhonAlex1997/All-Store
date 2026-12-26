package com.allstore.api.contabilidad.controller;

import com.allstore.api.contabilidad.dto.ComparacionSireResponse;
import com.allstore.api.contabilidad.service.SireService;
import com.allstore.api.facturacion.api.ClienteSire.Libro;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;

/** Propuesta del SIRE comparada con el registro del sistema (solo ADMIN, ver SecurityConfig). */
@RestController
@RequestMapping("/api/contabilidad/sire/{libro}/propuesta")
@RequiredArgsConstructor
public class SireController {

    private final SireService sireService;

    /** Pide a SUNAT la propuesta del mes. Ej: POST /api/contabilidad/sire/VENTAS/propuesta?periodo=2026-11 */
    @PostMapping
    public ComparacionSireResponse pedir(@PathVariable Libro libro, @RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth periodo) {
        return sireService.pedir(libro, periodo);
    }

    /** Avance del ticket; cuando SUNAT termina, la comparación. Se consulta cada pocos segundos. */
    @GetMapping("/{ticket}")
    public ComparacionSireResponse comparar(@PathVariable Libro libro, @PathVariable String ticket,
                                            @RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth periodo) {
        return sireService.comparar(libro, periodo, ticket);
    }
}
