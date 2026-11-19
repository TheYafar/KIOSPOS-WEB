package com.kioskpos.web.auth.security;

import com.kioskpos.web.auth.RolUsuario;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.lang.NonNull;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Soporte Técnico (el super admin dentro de un negocio) SOLO LEE: cualquier petición que cambie
 * algo (POST, PUT, PATCH, DELETE) se rechaza con 403. Así ayudar a un cliente nunca puede tocar
 * sus ventas, su caja ni su dinero.
 */
public class SoloLecturaSoporteFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest req, @NonNull HttpServletResponse res,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        String m = req.getMethod();
        boolean lee = "GET".equals(m) || "HEAD".equals(m) || "OPTIONS".equals(m);
        if (!lee && auth != null && auth.getPrincipal() instanceof KioskPrincipal p && p.rol() == RolUsuario.SOPORTE) {
            res.setStatus(HttpServletResponse.SC_FORBIDDEN);
            res.setContentType("application/json;charset=UTF-8");
            res.getWriter().write("{\"error\":\"Soporte Técnico solo puede ver, no cambiar nada.\"}");
            return;
        }
        chain.doFilter(req, res);
    }
}
