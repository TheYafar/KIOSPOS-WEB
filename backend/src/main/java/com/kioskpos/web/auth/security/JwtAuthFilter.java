package com.kioskpos.web.auth.security;

import com.kioskpos.web.tenant.NegocioContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Lee el Bearer JWT, lo valida y fija la identidad de la petición:
 *  - el {@link KioskPrincipal} en el SecurityContext (con authority ROLE_&lt;rol&gt;),
 *  - el negocio_id en {@link NegocioContext}, que es lo que activa la barrera de
 *    base de datos (Row Level Security) en cada transacción de esta petición.
 *
 * Siempre limpia NegocioContext al terminar (es un ThreadLocal y el hilo se reutiliza).
 * Un token ausente o inválido no se rechaza aquí: se deja pasar sin autenticar y es
 * la configuración de seguridad la que decide si el endpoint requería sesión.
 */
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final SesionVigenteService sesiones;

    public JwtAuthFilter(JwtService jwtService, SesionVigenteService sesiones) {
        this.jwtService = jwtService;
        this.sesiones = sesiones;
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        boolean contextSet = false;
        if (header != null && header.startsWith("Bearer ")) {
            try {
                KioskPrincipal p = jwtService.validar(header.substring(7));
                NegocioContext.set(p.negocioId());
                contextSet = true;
                // Token válido pero el usuario fue eliminado/desactivado (o su caja): sin sesión -> 401.
                if (sesiones != null && !sesiones.vigente(p)) {
                    throw new IllegalStateException("sesión revocada");
                }
                var auth = new UsernamePasswordAuthenticationToken(
                        p, null, List.of(new SimpleGrantedAuthority("ROLE_" + p.rol().name())));
                SecurityContextHolder.getContext().setAuthentication(auth);
            } catch (Exception e) {
                SecurityContextHolder.clearContext();
                if (contextSet) {
                    NegocioContext.clear();
                    contextSet = false;
                }
            }
        }
        try {
            chain.doFilter(request, response);
        } finally {
            if (contextSet) {
                NegocioContext.clear();
            }
        }
    }
}
