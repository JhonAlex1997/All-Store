package com.allstore.api.compra.controller;

import com.allstore.api.common.dto.PageResponse;
import com.allstore.api.common.idempotencia.SolicitudIdempotente;
import com.allstore.api.common.idempotencia.UnaVez;
import com.allstore.api.compra.dto.AnularCompraRequest;
import com.allstore.api.compra.dto.CompraRequest;
import com.allstore.api.compra.dto.CompraResponse;
import com.allstore.api.compra.dto.ValidezPeriodoResponse;
import com.allstore.api.compra.service.CompraService;
import com.allstore.api.compra.service.ValidezCompraService;
import org.springframework.format.annotation.DateTimeFormat;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;

/** Compras a proveedores (ADMIN y ALMACENERO, ver SecurityConfig). */
@RestController
@RequestMapping("/api/compras")
@RequiredArgsConstructor
public class CompraController {

    private final UnaVez unaVez;
    private final CompraService compraService;
    private final ValidezCompraService validezCompraService;

    /** Ej: GET /api/compras?periodo=2026-11&proveedorId=3 */
    @GetMapping
    public PageResponse<CompraResponse> listar(@RequestParam(required = false) String periodo,
                                               @RequestParam(required = false) Long proveedorId,
                                               @ParameterObject @PageableDefault(size = 20, sort = "fechaEmision", direction = Sort.Direction.DESC) Pageable pageable) {
        return compraService.listar(periodo, proveedorId, pageable);
    }

    @GetMapping("/{id}")
    public CompraResponse obtener(@PathVariable Long id) {
        return compraService.obtenerDetalle(id);
    }

    /** Registra la compra: la mercadería y los insumos entran al stock del local. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CompraResponse registrar(@Valid @RequestBody CompraRequest request,
        @RequestHeader(name = SolicitudIdempotente.CABECERA, required = false) String clave) {
        return unaVez.ejecutar(clave, "registrar-compra", CompraResponse.class,
                () -> compraService.registrar(request), request);
    }

    /** Pregunta a SUNAT si la factura o boleta del proveedor es válida, y guarda la respuesta. */
    @PostMapping("/{id}/validez")
    public CompraResponse validar(@PathVariable Long id) {
        return validezCompraService.validar(id);
    }

    /** Lo mismo con todas las del mes que aún no están conformes. Ej: POST /api/compras/validez?periodo=2026-11 */
    @PostMapping("/validez")
    public ValidezPeriodoResponse validarPeriodo(@RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth periodo) {
        return validezCompraService.validarPeriodo(periodo);
    }

    /** Anula la compra y saca del stock lo que había entrado. */
    @PostMapping("/{id}/anular")
    public CompraResponse anular(@PathVariable Long id, @Valid @RequestBody AnularCompraRequest request,
        @RequestHeader(name = SolicitudIdempotente.CABECERA, required = false) String clave) {
        return unaVez.ejecutar(clave, "anular-compra", CompraResponse.class,
                () -> compraService.anular(id, request), id, request);
    }
}
