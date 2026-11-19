package com.kioskpos.web.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.kioskpos.web.auth.security.KioskPrincipal;
import com.kioskpos.web.auth.security.SoloLecturaSoporteFilter;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** Un encargado no sube de rango, y Soporte Técnico solo lee. */
class PermisosEquipoTest {

    private final UsuarioService svc = new UsuarioService(null, null, null, null);
    private static KioskPrincipal p(RolUsuario r) { return new KioskPrincipal(1L, 1L, r, null); }

    @AfterEach
    void limpiar() { SecurityContextHolder.clearContext(); }

    @Test
    void elEncargadoSoloGestionaCajeros() {
        assertThatCode(() -> svc.exigirPuedeGestionar(p(RolUsuario.ENCARGADO), RolUsuario.CAJERO)).doesNotThrowAnyException();
        for (RolUsuario r : List.of(RolUsuario.DUENO, RolUsuario.ENCARGADO, RolUsuario.SOPORTE)) {
            assertThatThrownBy(() -> svc.exigirPuedeGestionar(p(RolUsuario.ENCARGADO), r)).isInstanceOf(AccessDeniedException.class);
        }
        assertThatCode(() -> svc.exigirPuedeGestionar(p(RolUsuario.DUENO), RolUsuario.ENCARGADO)).doesNotThrowAnyException();
        assertThatThrownBy(() -> svc.exigirPuedeGestionar(p(RolUsuario.CAJERO), RolUsuario.CAJERO)).isInstanceOf(AccessDeniedException.class);
    }

    private int pedir(RolUsuario rol, String metodo) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(p(rol), null, List.of()));
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        new SoloLecturaSoporteFilter().doFilter(new MockHttpServletRequest(metodo, "/api/clientes"), res, chain);
        return chain.getRequest() == null ? res.getStatus() : 200;
    }

    @Test
    void soporteSoloLee() throws Exception {
        assertThat(pedir(RolUsuario.SOPORTE, "GET")).isEqualTo(200);
        assertThat(pedir(RolUsuario.SOPORTE, "POST")).isEqualTo(403);
        assertThat(pedir(RolUsuario.SOPORTE, "PUT")).isEqualTo(403);
        assertThat(pedir(RolUsuario.SOPORTE, "DELETE")).isEqualTo(403);
        assertThat(pedir(RolUsuario.DUENO, "POST")).isEqualTo(200);
    }
}
