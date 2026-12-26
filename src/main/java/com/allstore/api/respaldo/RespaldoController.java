package com.allstore.api.respaldo;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Copias de seguridad de la base de datos (solo ADMIN, ver SecurityConfig). */
@RestController
@RequestMapping("/api/sistema/respaldos")
@RequiredArgsConstructor
public class RespaldoController {

    private final RespaldoService respaldoService;

    @GetMapping
    public RespaldoResponse estado() {
        return respaldoService.estado();
    }

    /** Hace una copia ahora y responde cuando está verificada. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RespaldoResponse.Copia crear() {
        return respaldoService.crear();
    }

    /** Descarga una copia para guardarla fuera del servidor. Contiene todos los datos del negocio. */
    @GetMapping("/{nombre}")
    public ResponseEntity<Resource> descargar(@PathVariable String nombre) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(nombre).build().toString())
                .body(new FileSystemResource(respaldoService.paraDescargar(nombre)));
    }
}
