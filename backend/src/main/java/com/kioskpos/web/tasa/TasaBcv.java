package com.kioskpos.web.tasa;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Una tasa del dólar publicada por el BCV, por su fecha valor (tabla global, sin RLS). */
@Entity
@Table(name = "tasas_bcv")
@Getter
@Setter
@NoArgsConstructor
public class TasaBcv {

    @Id
    @Column(name = "fecha_valor")
    private LocalDate fechaValor;

    @Column(nullable = false, precision = 18, scale = 8)
    private BigDecimal usd;

    @Column(nullable = false, length = 20)
    private String fuente;

    @Column(name = "actualizado_at", nullable = false)
    private Instant actualizadoAt;
}
