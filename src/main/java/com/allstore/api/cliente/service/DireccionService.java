package com.allstore.api.cliente.service;

import com.allstore.api.cliente.dto.DireccionRequest;
import com.allstore.api.cliente.dto.DireccionResponse;
import com.allstore.api.cliente.entity.Cliente;
import com.allstore.api.cliente.entity.ClienteDireccion;
import com.allstore.api.cliente.repository.ClienteDireccionRepository;
import com.allstore.api.cliente.repository.ClienteRepository;
import com.allstore.api.common.exception.BusinessException;
import com.allstore.api.common.exception.ResourceNotFoundException;
import com.allstore.api.common.version.Versiones;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

/** Direcciones de entrega de un cliente: se eligen en la venta y llenan la llegada de la guía de remisión. */
@Service
@RequiredArgsConstructor
public class DireccionService {

    static final int MAXIMO_POR_CLIENTE = 30;

    private final ClienteDireccionRepository direccionRepository;
    private final ClienteRepository clienteRepository;

    @Transactional(readOnly = true)
    public List<DireccionResponse> listar(Long clienteId) {
        cliente(clienteId);
        return direccionRepository.findByClienteIdAndActivoTrueOrderByNombre(clienteId).stream()
                .map(DireccionResponse::from).toList();
    }

    @Transactional
    public DireccionResponse crear(Long clienteId, DireccionRequest request) {
        Cliente cliente = cliente(clienteId);
        if (cliente.isGenerico()) {
            throw new BusinessException("\"Clientes varios\" no tiene direcciones de entrega; registra al cliente");
        }
        if (direccionRepository.countByClienteIdAndActivoTrue(clienteId) >= MAXIMO_POR_CLIENTE) {
            throw new BusinessException("Un cliente puede tener hasta " + MAXIMO_POR_CLIENTE + " direcciones de entrega");
        }
        ClienteDireccion direccion = new ClienteDireccion();
        direccion.setCliente(cliente);
        aplicar(direccion, request, 0L);
        return DireccionResponse.from(direccionRepository.save(direccion));
    }

    @Transactional
    public DireccionResponse actualizar(Long clienteId, Long id, DireccionRequest request, Long version) {
        ClienteDireccion direccion = obtener(clienteId, id);
        Versiones.verificar(version, direccion, "esta dirección");
        aplicar(direccion, request, id);
        direccionRepository.flush(); // la versión nueva va en la respuesta
        return DireccionResponse.from(direccion);
    }

    /** Las ventas guardan una copia de la dirección, así que quitarla no cambia ningún comprobante. */
    @Transactional
    public void quitar(Long clienteId, Long id) {
        obtener(clienteId, id).setActivo(false);
    }

    /** Para la venta: una dirección vigente de ese cliente. */
    @Transactional(readOnly = true)
    public ClienteDireccion paraVenta(Long clienteId, Long id) {
        ClienteDireccion direccion = direccionRepository.findById(id)
                .filter(d -> d.getCliente().getId().equals(clienteId))
                .orElseThrow(() -> new BusinessException("La dirección de entrega no es de este cliente"));
        if (!direccion.isActivo()) {
            throw new BusinessException("La dirección de entrega \"" + direccion.getNombre() + "\" ya no está vigente");
        }
        return direccion;
    }

    private void aplicar(ClienteDireccion direccion, DireccionRequest request, Long id) {
        String nombre = request.nombre().trim().replaceAll("\\s+", " ");
        if (direccionRepository.existsByClienteIdAndActivoTrueAndNombreIgnoreCaseAndIdNot(
                direccion.getCliente().getId(), nombre, id)) {
            throw new BusinessException("El cliente ya tiene una dirección llamada \"" + nombre + "\"");
        }
        direccion.setNombre(nombre);
        direccion.setDireccion(request.direccion().trim().replaceAll("\\s+", " "));
        direccion.setUbigeo(limpiar(request.ubigeo()));
        direccion.setReferencia(limpiar(request.referencia()));
        direccion.setContacto(limpiar(request.contacto()));
        direccion.setTelefono(limpiar(request.telefono()));
    }

    private ClienteDireccion obtener(Long clienteId, Long id) {
        return direccionRepository.findById(id)
                .filter(d -> d.getCliente().getId().equals(clienteId) && d.isActivo())
                .orElseThrow(() -> new ResourceNotFoundException("Dirección", id));
    }

    private Cliente cliente(Long id) {
        return clienteRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Cliente", id));
    }

    private static String limpiar(String texto) {
        return StringUtils.hasText(texto) ? texto.trim() : null;
    }
}
