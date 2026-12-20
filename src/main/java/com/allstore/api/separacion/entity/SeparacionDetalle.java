package com.allstore.api.separacion.entity;

import com.allstore.api.venta.entity.LineaCotizada;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/** Una prenda separada, con el precio que se respeta al entregar. */
@Getter
@Setter
@Entity
@Table(name = "separacion_detalle")
public class SeparacionDetalle extends LineaCotizada {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "separacion_id")
    private Separacion separacion;
}
