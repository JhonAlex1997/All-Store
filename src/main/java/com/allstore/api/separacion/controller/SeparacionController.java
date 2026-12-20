package com.allstore.api.separacion.controller;

import com.allstore.api.common.dto.PageResponse;
import com.allstore.api.common.idempotencia.SolicitudIdempotente;
import com.allstore.api.common.version.Versiones;
import com.allstore.api.impresion.FormatoImpresion;
import com.allstore.api.impresion.ImpresionService;
import com.allstore.api.separacion.dto.AnularSeparacionRequest;
import com.allstore.api.separacion.dto.EntregarSeparacionRequest;
import com.allstore.api.separacion.dto.SeparacionRequest;
import com.allstore.api.separacion.dto.SeparacionResponse;
import com.allstore.api.separacion.entity.Separacion;
import com.allstore.api.separacion.service.SeparacionService;
import com.allstore.api.venta.dto.PagoRequest;
import com.allstore.api.venta.dto.VentaResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Separaciones con adelanto (administrador y caja): se separa y se abona con la caja abierta, se entrega
 * en la caja con POST /{id}/entrega (comprobante por el total con el adelanto aplicado).
 */
@RestController
@RequestMapping("/api/separaciones")
@RequiredArgsConstructor
public class SeparacionController {

    private final SeparacionService separacionService;

    /** Ej: GET /api/separaciones?vigencia=VENCIDA o ?estado=PENDIENTE&busqueda=45678912 */
    @GetMapping
    public PageResponse<SeparacionResponse> listar(
            @RequestParam(required = false) Long establecimientoId,
            @RequestParam(required = false) Separacion.Estado estado,
            @RequestParam(required = false) String vigencia,
            @RequestParam(required = false) String busqueda,
            @ParameterObject @PageableDefault(size = 25, sort = "id", direction = Sort.Direction.DESC) Pageable pageable) {
        return separacionService.listar(establecimientoId, estado, vigencia, busqueda, pageable);
    }

    @GetMapping("/{id}")
    public SeparacionResponse obtener(@PathVariable Long id) {
        return separacionService.obtener(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SeparacionResponse crear(@Valid @RequestBody SeparacionRequest request,
                                    @RequestHeader(name = SolicitudIdempotente.CABECERA, required = false) String clave) {
        return separacionService.crear(request, clave);
    }

    @PostMapping("/{id}/abonos")
    public SeparacionResponse abonar(@PathVariable Long id, @Valid @RequestBody PagoRequest request,
                                     @RequestHeader(name = SolicitudIdempotente.CABECERA, required = false) String clave) {
        return separacionService.abonar(id, request, clave);
    }

    @PostMapping("/{id}/extender")
    public SeparacionResponse extender(@PathVariable Long id,
                                       @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
        return separacionService.extender(id, Versiones.deIfMatch(ifMatch));
    }

    @PostMapping("/{id}/anular")
    public SeparacionResponse anular(@PathVariable Long id, @Valid @RequestBody AnularSeparacionRequest request,
                                     @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
        return separacionService.anular(id, request, Versiones.deIfMatch(ifMatch));
    }

    @PostMapping("/{id}/entrega")
    @ResponseStatus(HttpStatus.CREATED)
    public VentaResponse entregar(@PathVariable Long id, @Valid @RequestBody EntregarSeparacionRequest request,
                                  @RequestHeader(name = SolicitudIdempotente.CABECERA, required = false) String clave) {
        return separacionService.entregar(id, request, clave);
    }

    @GetMapping("/{id}/recibo")
    public ResponseEntity<byte[]> recibo(@PathVariable Long id, @RequestParam(defaultValue = "TICKET") FormatoImpresion formato) {
        ImpresionService.Pdf pdf = separacionService.recibo(id, formato);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(pdf.nombreArchivo()).build().toString())
                .body(pdf.contenido());
    }
}
