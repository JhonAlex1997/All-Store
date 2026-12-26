package com.allstore.api.contabilidad.controller;

import com.allstore.api.contabilidad.service.PaqueteContadorService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.YearMonth;

/** Los comprobantes del mes para el contador (solo ADMIN, ver SecurityConfig). */
@RestController
@RequestMapping("/api/contabilidad/paquete")
@RequiredArgsConstructor
public class PaqueteContadorController {

    private final PaqueteContadorService paqueteContadorService;

    /** ZIP con XML, CDR, PDF y resumen. Ej: GET /api/contabilidad/paquete?periodo=2026-11&pdf=false */
    @GetMapping
    public ResponseEntity<Resource> descargar(@RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth periodo,
                                              @RequestParam(defaultValue = "true") boolean pdf) throws IOException {
        PaqueteContadorService.Paquete paquete = paqueteContadorService.generar(periodo, pdf);
        long bytes = Files.size(paquete.archivo());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/zip"))
                .contentLength(bytes)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(paquete.nombre()).build().toString())
                // El temporal se borra solo al terminar (o cortarse) la descarga.
                .body(new InputStreamResource(Files.newInputStream(paquete.archivo(), StandardOpenOption.DELETE_ON_CLOSE)));
    }
}
