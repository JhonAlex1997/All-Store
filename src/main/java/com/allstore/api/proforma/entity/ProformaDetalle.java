package com.allstore.api.proforma.entity;

import com.allstore.api.venta.entity.ComprobanteDetalle;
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

/** Una prenda cotizada, con el precio calculado igual que en la caja (por mayor, campaña, descuento). */
@Getter
@Setter
@Entity
@Table(name = "proforma_detalle")
public class ProformaDetalle extends LineaCotizada {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "proforma_id")
    private Proforma proforma;

    /** La línea tal como la calculó la caja. */
    public static ProformaDetalle de(ComprobanteDetalle d) {
        ProformaDetalle p = new ProformaDetalle();
        p.copiarDe(d);
        return p;
    }
}
