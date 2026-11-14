package com.kioskpos.web.tasa;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** Lectura de las fuentes de la tasa (sin red) y protección contra datos absurdos. */
class TasaFuentesTest {

    // Fragmento con la misma forma que la página principal del BCV.
    static final String HTML = """
            <div id="euro" class="col-sm-12 col-xs-12 "><div class="field-content"><div class="row recuadrotsmc">
            <div class="col-sm-6 col-xs-6 centrado"><strong> 1.010,56078251 </strong></div></div></div></div>
            <div id="dolar" class="col-sm-12 col-xs-12 "><div class="field-content"><div class="row recuadrotsmc">
            <div class="col-sm-6 col-xs-6"><img src="x.png"/> <span> USD</span></div>
            <div class="col-sm-6 col-xs-6 centrado"><strong> 914,02180000 </strong></div></div></div></div>
            <div class="pull-right dinpro center">Fecha Valor:  <span class="date-display-single" property="dc:date"
              datatype="xsd:dateTime" content="2026-11-16T00:00:00-04:00">Lunes, 16 Noviembre  2026</span></div>
            """;

    @Test
    void leeElDolarYLaFechaValorDelBcv() {
        TasaService.Lectura l = TasaService.desdeHtmlBcv(HTML);
        assertThat(l).isNotNull();
        assertThat(l.usd()).isEqualByComparingTo("914.0218");
        assertThat(l.fechaValor()).isEqualTo(LocalDate.of(2026, 11, 16));
        assertThat(TasaService.redondear(l)).isEqualTo(915);
    }

    @Test
    void sinAtributoContentLeeLaFechaEnTexto() {
        String html = HTML.replace("content=\"2026-11-16T00:00:00-04:00\"", "");
        assertThat(TasaService.desdeHtmlBcv(html).fechaValor()).isEqualTo(LocalDate.of(2026, 11, 16));
    }

    @Test
    void paginaSinDolarDevuelveNull() {
        assertThat(TasaService.desdeHtmlBcv("<html>mantenimiento</html>")).isNull();
        assertThat(TasaService.desdeHtmlBcv(null)).isNull();
    }

    @Test
    void respaldoTomaLaFechaDeDolarapi() throws Exception {
        var n = new ObjectMapper().readTree("{\"promedio\": 911.6243, \"fechaActualizacion\": \"2026-11-13T00:00:00-04:00\"}");
        TasaService.Lectura l = TasaService.desdeJsonRespaldo(n);
        assertThat(l.fechaValor()).isEqualTo(LocalDate.of(2026, 11, 13));
        assertThat(TasaService.redondear(l)).isEqualTo(912);
    }

    @Test
    void publicadaYVigenteSeparadasPorFechaValor() {
        TasaService s = new TasaService("http://127.0.0.1:9/x", "http://127.0.0.1:9/x", 15);
        LocalDate hoy = TasaService.hoy();
        s.aceptar(new TasaService.Lectura(new BigDecimal("911.6243"), hoy.minusDays(1), "BCV"));
        s.aceptar(new TasaService.Lectura(new BigDecimal("914.0218"), hoy.plusDays(2), "BCV"));
        assertThat(TasaService.redondear(s.publicada())).isEqualTo(915);
        assertThat(TasaService.redondear(s.vigente())).isEqualTo(912);
    }

    @Test
    void ignoraUnSaltoAbsurdo() {
        TasaService s = new TasaService("http://127.0.0.1:9/x", "http://127.0.0.1:9/x", 15);
        LocalDate hoy = TasaService.hoy();
        assertThat(s.aceptar(new TasaService.Lectura(new BigDecimal("911.62"), hoy, "BCV"))).isTrue();
        assertThat(s.aceptar(new TasaService.Lectura(new BigDecimal("9.1162"), hoy.plusDays(1), "BCV"))).isFalse();
        assertThat(TasaService.redondear(s.publicada())).isEqualTo(912);
        assertThat(TasaService.saltoAbsurdo(new BigDecimal("900"), new BigDecimal("990"))).isFalse();
    }
}
