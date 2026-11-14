package com.kioskpos.web.tasa;

import com.kioskpos.web.negocio.Negocio;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Service;

/**
 * Tasa con la que COBRA un negocio, calculada en el servidor (no en la caja):
 *  - BCV:    la BCV del día (ya redondeada hacia arriba al Bs).
 *  - AJUSTE: BCV + aumento (% o Bs fijos), redondeada hacia arriba al Bs.
 *  - MANUAL: una tasa fija que pone el dueño.
 * Devuelve null si depende de la BCV y no se ha podido traer (la caja usa la suya).
 */
@Service
public class TasaNegocioService {

    /** Margen aceptado entre la tasa que usó la caja y la del negocio (ventas sin internet). */
    public static final BigDecimal TOLERANCIA_PCT = new BigDecimal("3");

    private final TasaService tasaService;

    public TasaNegocioService(TasaService tasaService) {
        this.tasaService = tasaService;
    }

    public BigDecimal efectiva(Negocio n) {
        return efectiva(n, alPublicarse(n));
    }

    /** ¿El negocio cobra con la tasa nueva apenas el BCV la publica? (si no, desde su fecha valor) */
    public static boolean alPublicarse(Negocio n) {
        return !"FECHA_VALOR".equals(n.getTasaPublicacion());
    }

    /** La tasa del negocio calculada sobre la BCV más nueva (true) o la que rige hoy (false). */
    public BigDecimal efectiva(Negocio n, boolean bcvPublicada) {
        boolean fija = "MANUAL".equals(n.getTasaModo()) && n.getTasaManual() != null && n.getTasaManual().signum() > 0;
        return calcular(n.getTasaModo(), n.getTasaAjusteTipo(), n.getTasaAjuste(), n.getTasaManual(),
                fija ? null : tasaService.bcv(bcvPublicada));
    }

    /** BCV (sin ajuste) con la que cobra este negocio. */
    public Integer bcv(Negocio n) {
        return tasaService.bcv(alPublicarse(n));
    }

    /**
     * ¿Sirve la tasa que usó la caja? Vale la del negocio, y también la calculada con la otra BCV
     * (la publicada o la vigente): así, el rato en que el BCV publica una nueva y la caja aún no
     * la tomó, la venta no se rechaza.
     */
    public boolean aceptable(Negocio n, BigDecimal usada) {
        return dentroDelMargen(usada, efectiva(n, true)) || dentroDelMargen(usada, efectiva(n, false));
    }

    /** Cálculo puro (para pruebas): mismo criterio que la pantalla de Configuración. */
    public static BigDecimal calcular(String modo, String ajusteTipo, BigDecimal ajuste, BigDecimal manual, Integer bcv) {
        if ("MANUAL".equals(modo) && manual != null && manual.signum() > 0) {
            return manual.setScale(2, RoundingMode.HALF_UP);
        }
        // MANUAL sin tasa escrita todavía: se cobra a la BCV (igual que la pantalla).
        if (bcv == null || bcv <= 0) {
            return null;
        }
        BigDecimal base = BigDecimal.valueOf(bcv);
        if ("AJUSTE".equals(modo) && ajuste != null && ajuste.signum() > 0) {
            BigDecimal extra = "BS".equals(ajusteTipo) ? ajuste : base.multiply(ajuste).divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
            return base.add(extra).setScale(0, RoundingMode.CEILING).setScale(2, RoundingMode.UNNECESSARY);
        }
        return base.setScale(2, RoundingMode.UNNECESSARY);
    }

    /** ¿La tasa que mandó la caja está dentro del margen de la del negocio? */
    public static boolean dentroDelMargen(BigDecimal usada, BigDecimal delNegocio) {
        if (delNegocio == null || delNegocio.signum() <= 0) {
            return true; // no hay con qué comparar (BCV caída): se acepta la de la caja
        }
        BigDecimal dif = usada.subtract(delNegocio).abs()
                .multiply(BigDecimal.valueOf(100)).divide(delNegocio, 4, RoundingMode.HALF_UP);
        return dif.compareTo(TOLERANCIA_PCT) <= 0;
    }

    /**
     * Venta que llegó de la cola: ¿su tasa coincide con la del negocio sobre ALGUNA tasa BCV
     * de esos días? (la de la caja pudo ser la de ayer o la recién publicada). Sin histórico: sí.
     */
    public boolean aceptableEnCola(Negocio n, BigDecimal usada, java.time.LocalDate dia) {
        if ("MANUAL".equals(n.getTasaModo()) && n.getTasaManual() != null && n.getTasaManual().signum() > 0) {
            return dentroDelMargen(usada, n.getTasaManual());
        }
        java.util.List<Integer> cercanas = tasaService.bcvAlrededorDe(dia);
        if (cercanas.isEmpty()) return true;
        for (Integer bcv : cercanas) {
            BigDecimal e = calcular(n.getTasaModo(), n.getTasaAjusteTipo(), n.getTasaAjuste(), n.getTasaManual(), bcv);
            if (dentroDelMargen(usada, e)) return true;
        }
        return false;
    }
}
