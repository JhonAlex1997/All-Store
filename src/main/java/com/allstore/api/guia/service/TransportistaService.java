package com.allstore.api.guia.service;

import com.allstore.api.cliente.dto.ConsultaDocumentoResponse;
import com.allstore.api.cliente.entity.TipoDocumentoIdentidad;
import com.allstore.api.cliente.service.ConsultaDocumentoService;
import com.allstore.api.common.exception.BusinessException;
import com.allstore.api.guia.dto.TransportistaResponse;
import com.allstore.api.guia.repository.GuiaRemisionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Busca una empresa de transporte por RUC: primero en las guías ya emitidas (gratis y con su registro MTC), luego en SUNAT. */
@Service
@RequiredArgsConstructor
public class TransportistaService {

    private final GuiaRemisionRepository guiaRepository;
    private final ConsultaDocumentoService consultaDocumentoService;

    @Transactional(readOnly = true)
    public TransportistaResponse buscar(String ruc) {
        String limpio = ruc.trim();
        TipoDocumentoIdentidad.RUC.validar(limpio).ifPresent(error -> {
            throw new BusinessException(error);
        });
        return guiaRepository.findFirstByTransportistaRucOrderByIdDesc(limpio)
                .map(g -> new TransportistaResponse(limpio, g.getTransportistaRazonSocial(), g.getTransportistaRegistroMtc(),
                        null, null, "GUIA_ANTERIOR"))
                .orElseGet(() -> {
                    ConsultaDocumentoResponse r = consultaDocumentoService.consultar(TipoDocumentoIdentidad.RUC, limpio);
                    return new TransportistaResponse(limpio, r.nombre(), null, r.estado(), r.condicion(), r.fuente());
                });
    }
}
