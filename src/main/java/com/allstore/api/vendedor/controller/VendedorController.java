package com.allstore.api.vendedor.controller;

import com.allstore.api.common.version.Versiones;
import com.allstore.api.vendedor.dto.VendedorRequest;
import com.allstore.api.vendedor.dto.VendedorResponse;
import com.allstore.api.vendedor.service.VendedorService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Vendedores y su comisión. La caja los lista para elegir quién atendió; el administrador los gestiona. */
@RestController
@RequestMapping("/api/vendedores")
@RequiredArgsConstructor
public class VendedorController {

    private final VendedorService vendedorService;

    @GetMapping
    public List<VendedorResponse> listar(@RequestParam(defaultValue = "false") boolean soloActivos) {
        return vendedorService.listar(soloActivos);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public VendedorResponse crear(@Valid @RequestBody VendedorRequest request) {
        return vendedorService.crear(request);
    }

    @PutMapping("/{id}")
    public VendedorResponse actualizar(@PathVariable Long id, @Valid @RequestBody VendedorRequest request,
                                       @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
        return vendedorService.actualizar(id, request, Versiones.deIfMatch(ifMatch));
    }
}
