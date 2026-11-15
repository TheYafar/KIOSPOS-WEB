package com.kioskpos.web.seguridad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** El secreto TOTP se guarda cifrado; uno viejo en texto plano se sigue leyendo. */
class CifradoServiceTest {

    private final CifradoService c = new CifradoService("una-clave-larga-de-prueba", "jwt-x");

    @Test
    void ciftaYDescifra() {
        String g = c.cifrar("JBSWY3DPEHPK3PXP");
        assertThat(g).startsWith("v1:").doesNotContain("JBSWY3DPEHPK3PXP");
        assertThat(g.length()).isLessThanOrEqualTo(200);
        assertThat(c.descifrar(g)).isEqualTo("JBSWY3DPEHPK3PXP");
        assertThat(c.cifrar("JBSWY3DPEHPK3PXP")).isNotEqualTo(g); // iv distinto cada vez
    }

    @Test
    void textoPlanoDeAntesSeLeeTalCual() {
        assertThat(c.descifrar("JBSWY3DPEHPK3PXP")).isEqualTo("JBSWY3DPEHPK3PXP");
        assertThat(c.descifrar(null)).isNull();
    }

    @Test
    void conOtraClaveNoSeDescifra() {
        String g = c.cifrar("JBSWY3DPEHPK3PXP");
        assertThatThrownBy(() -> new CifradoService("otra-clave", "jwt-x").descifrar(g)).isInstanceOf(IllegalStateException.class);
    }
}
