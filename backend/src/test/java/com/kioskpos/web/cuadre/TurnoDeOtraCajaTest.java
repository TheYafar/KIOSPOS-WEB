package com.kioskpos.web.cuadre;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.kioskpos.web.auth.RolUsuario;
import com.kioskpos.web.auth.security.KioskPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

/** Una caja solo toca sus propios turnos; el dueño/encargado, cualquiera de su negocio. */
class TurnoDeOtraCajaTest {

    @Test
    void laCajaSoloTocaSuTurno() {
        KioskPrincipal caja1 = new KioskPrincipal(5L, 1L, RolUsuario.CAJERO, 1L);
        assertThatCode(() -> CuadreService.exigirCajaDe(1L, caja1)).doesNotThrowAnyException();
        assertThatThrownBy(() -> CuadreService.exigirCajaDe(2L, caja1)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void elDuenoTocaCualquieraYUnCajeroSinCajaNinguna() {
        assertThatCode(() -> CuadreService.exigirCajaDe(2L, new KioskPrincipal(1L, 1L, RolUsuario.DUENO, null)))
                .doesNotThrowAnyException();
        assertThatCode(() -> CuadreService.exigirCajaDe(2L, new KioskPrincipal(2L, 1L, RolUsuario.ENCARGADO, null)))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> CuadreService.exigirCajaDe(2L, new KioskPrincipal(3L, 1L, RolUsuario.CAJERO, null)))
                .isInstanceOf(AccessDeniedException.class);
    }
}
