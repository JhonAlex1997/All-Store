package com.allstore.api.cliente.entity;

import com.allstore.api.common.entity.EntidadVersionada;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Dirección de entrega de un cliente (almacén, tienda, sucursal). La dirección fiscal es la de la ficha
 * del cliente; estas son a dónde se lleva la mercadería. Las ventas guardan una copia, así que quitarla
 * (se desactiva) no cambia ningún comprobante.
 */
@Getter
@Setter
@Entity
@Table(name = "cliente_direccion")
public class ClienteDireccion extends EntidadVersionada {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cliente_id", updatable = false)
    private Cliente cliente;

    /** Cómo la llama el cliente: "Almacén Gamarra", "Tienda Arequipa". */
    @Column(nullable = false, length = 60)
    private String nombre;

    @Column(nullable = false, length = 250)
    private String direccion;

    /** Ubigeo INEI de 6 dígitos (lo exige la guía de remisión). */
    @Column(length = 6)
    private String ubigeo;

    @Column(length = 150)
    private String referencia;

    /** Quién recibe. */
    @Column(length = 100)
    private String contacto;

    @Column(length = 20)
    private String telefono;

    @Column(nullable = false)
    private boolean activo = true;
}
