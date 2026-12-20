package com.allstore.api.vendedor.service;

import com.allstore.api.common.exception.BusinessException;
import com.allstore.api.common.exception.ResourceNotFoundException;
import com.allstore.api.common.version.Versiones;
import com.allstore.api.vendedor.dto.VendedorRequest;
import com.allstore.api.vendedor.dto.VendedorResponse;
import com.allstore.api.vendedor.entity.Vendedor;
import com.allstore.api.vendedor.repository.VendedorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

@Service
@RequiredArgsConstructor
public class VendedorService {

    private final VendedorRepository vendedorRepository;

    /** @param soloActivos los que se pueden elegir en la caja */
    @Transactional(readOnly = true)
    public List<VendedorResponse> listar(boolean soloActivos) {
        return (soloActivos ? vendedorRepository.findByActivoTrueOrderByNombreAsc() : vendedorRepository.findAllByOrderByNombreAsc())
                .stream().map(VendedorResponse::from).toList();
    }

    @Transactional
    public VendedorResponse crear(VendedorRequest request) {
        String nombre = nombre(request);
        if (vendedorRepository.existsByNombreIgnoreCase(nombre)) {
            throw new BusinessException("Ya existe el vendedor " + nombre);
        }
        Vendedor vendedor = new Vendedor();
        aplicar(vendedor, request, nombre);
        return VendedorResponse.from(vendedorRepository.saveAndFlush(vendedor));
    }

    @Transactional
    public VendedorResponse actualizar(Long id, VendedorRequest request, Long version) {
        Vendedor vendedor = vendedorRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Vendedor", id));
        Versiones.verificar(version, vendedor, "este vendedor");
        String nombre = nombre(request);
        if (vendedorRepository.existsByNombreIgnoreCaseAndIdNot(nombre, id)) {
            throw new BusinessException("Ya existe el vendedor " + nombre);
        }
        aplicar(vendedor, request, nombre);
        vendedorRepository.flush(); // la versión nueva va en la respuesta
        return VendedorResponse.from(vendedor);
    }

    /** Para la venta: el vendedor elegido, que debe estar activo. */
    @Transactional(readOnly = true)
    public Vendedor paraVenta(Long id) {
        Vendedor vendedor = vendedorRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Vendedor", id));
        if (!vendedor.isActivo()) {
            throw new BusinessException("El vendedor " + vendedor.getNombre() + " está inactivo");
        }
        return vendedor;
    }

    private static void aplicar(Vendedor v, VendedorRequest r, String nombre) {
        v.setNombre(nombre);
        v.setDocumento(StringUtils.hasText(r.documento()) ? r.documento().trim().toUpperCase() : null);
        v.setPorcentajeComision(r.porcentajeComision());
        v.setActivo(r.activo() == null || r.activo());
    }

    private static String nombre(VendedorRequest r) {
        return r.nombre().trim().replaceAll("\\s+", " ");
    }
}
