package com.kioskpos.web.auth;

import com.kioskpos.web.tenant.NegocioContext;
import java.util.List;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Alta y gestión de usuarios del negocio actual (el de la sesión). Se ejecuta con
 * {@link NegocioContext} ya fijado por el filtro de JWT, así que todo pasa por RLS.
 *
 * Diferencia con el escritorio: las contraseñas y los PIN se guardan con BCrypt,
 * nunca en texto plano.
 */
@Service
public class UsuarioService {

    private com.kioskpos.web.auth.security.SesionVigenteService sesiones;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setSesiones(com.kioskpos.web.auth.security.SesionVigenteService sesiones) {
        this.sesiones = sesiones;
    }

    /** Que las sesiones abiertas del usuario/caja dejen de valer ya (sin esperar el caché). */
    private void olvidarSesiones() {
        if (sesiones != null) sesiones.olvidar();
    }

    private final UsuarioRepository usuarioRepository;
    private final CuentaLoginRepository cuentaLoginRepository;
    private final PasswordEncoder passwordEncoder;
    private final com.kioskpos.web.demo.DemoGuard demoGuard;

    public UsuarioService(UsuarioRepository usuarioRepository,
                          CuentaLoginRepository cuentaLoginRepository,
                          PasswordEncoder passwordEncoder,
                          com.kioskpos.web.demo.DemoGuard demoGuard) {
        this.usuarioRepository = usuarioRepository;
        this.cuentaLoginRepository = cuentaLoginRepository;
        this.passwordEncoder = passwordEncoder;
        this.demoGuard = demoGuard;
    }

    /** Crea un usuario que entra con correo+contraseña (DUENO o ENCARGADO). */
    @Transactional
    public Usuario crearConCorreo(String nombreCompleto, RolUsuario rol, String email, String password) {
        if (rol != RolUsuario.DUENO && rol != RolUsuario.ENCARGADO && rol != RolUsuario.SOPORTE) {
            throw new IllegalArgumentException("Este rol no usa correo+contraseña");
        }
        // En la demo no se crean cuentas con correo: reservaría correos reales de otras personas.
        demoGuard.exigirNoDemo(NegocioContext.require(), "crear usuarios con correo");
        exigirTexto(nombreCompleto, "El nombre completo es obligatorio");
        exigirTexto(email, "El correo es obligatorio");
        exigirTexto(password, "La contraseña es obligatoria");
        if (password.trim().length() < 8) {
            throw new IllegalArgumentException("La contraseña debe tener al menos 8 caracteres");
        }
        String correo = email.trim().toLowerCase();
        if (cuentaLoginRepository.existsByEmail(correo)) {
            throw new IllegalArgumentException("Ya existe una cuenta con el correo '" + correo + "'");
        }

        Usuario usuario = new Usuario();
        usuario.setNegocioId(NegocioContext.require());
        usuario.setNombreCompleto(nombreCompleto.trim());
        usuario.setRol(rol);
        usuario.setActivo(true);
        usuario.setEsSoporte(rol == RolUsuario.SOPORTE);
        usuario = usuarioRepository.saveAndFlush(usuario);

        CuentaLogin cuenta = new CuentaLogin();
        cuenta.setEmail(correo);
        cuenta.setPasswordHash(passwordEncoder.encode(password));
        cuenta.setNegocioId(usuario.getNegocioId());
        cuenta.setUsuarioId(usuario.getId());
        cuenta.setActivo(true);
        cuentaLoginRepository.save(cuenta);

        return usuario;
    }

    /** Crea un cajero, que entra con PIN sobre una caja registrada. */
    @Transactional
    public Usuario crearCajero(String nombreCompleto, String pin) {
        exigirTexto(nombreCompleto, "El nombre completo es obligatorio");
        exigirPin(pin);
        Usuario cajero = new Usuario();
        cajero.setNegocioId(NegocioContext.require());
        cajero.setNombreCompleto(nombreCompleto.trim());
        cajero.setRol(RolUsuario.CAJERO);
        cajero.setPinHash(passwordEncoder.encode(pin.trim()));
        cajero.setActivo(true);
        return usuarioRepository.save(cajero);
    }

    /**
     * El usuario "Soporte Técnico" (uriel) del negocio en contexto. Es VISIBLE en la
     * lista del cliente y el dueño puede desactivarlo (CLAUDE.md §4). No tiene login
     * propio: al super admin lo usa para entrar al negocio desde su panel. Se crea la
     * primera vez si no existe (y crearSiNoHay=true); si ya existe se devuelve tal cual
     * (aunque esté desactivado, para respetar que el dueño lo haya apagado).
     */
    @Transactional
    public Usuario soporteTecnico(boolean crearSiNoHay) {
        List<Usuario> existentes = usuarioRepository.findByRol(RolUsuario.SOPORTE);
        if (!existentes.isEmpty()) {
            return existentes.get(0);
        }
        if (!crearSiNoHay) {
            return null;
        }
        Usuario s = new Usuario();
        s.setNegocioId(NegocioContext.require());
        s.setNombreCompleto("Soporte Técnico");
        s.setRol(RolUsuario.SOPORTE);
        s.setEsSoporte(true);
        s.setActivo(true);
        return usuarioRepository.save(s);
    }

    @Transactional(readOnly = true)
    public List<Usuario> listar() {
        return usuarioRepository.findByActivoTrue();
    }

    /**
     * Cajeros activos del negocio de la sesión. Es @Transactional a propósito: el
     * llamador (AuthService) fija el NegocioContext ANTES de invocar este método, y
     * como es una llamada a otro bean (proxy), la transacción empieza aquí con el
     * contexto ya puesto, de modo que el TenantAwareJpaTransactionManager aplica el
     * SET LOCAL del negocio y RLS deja ver las filas. (Una consulta derivada llamada
     * en línea, sin este límite transaccional, no dispara ese SET y RLS cierra.)
     */
    @Transactional(readOnly = true)
    public List<Usuario> listarCajerosActivos() {
        return usuarioRepository.findByRolAndActivoTrue(RolUsuario.CAJERO);
    }

    /**
     * Quién gestiona a quién: el dueño, a todos (Soporte solo se puede desactivar); el encargado,
     * solo a los cajeros. Así un encargado no puede crear un dueño ni cambiarle la clave al dueño.
     */
    public void exigirPuedeGestionar(com.kioskpos.web.auth.security.KioskPrincipal actor, RolUsuario objetivo) {
        if (actor == null) {
            throw new org.springframework.security.access.AccessDeniedException("Sin sesión");
        }
        if (actor.rol() == RolUsuario.DUENO) return;
        if (actor.rol() == RolUsuario.ENCARGADO && objetivo == RolUsuario.CAJERO) return;
        throw new org.springframework.security.access.AccessDeniedException("Solo el dueño puede gestionar dueños, encargados y Soporte");
    }

    @Transactional(readOnly = true)
    public void exigirPuedeGestionar(com.kioskpos.web.auth.security.KioskPrincipal actor, Long usuarioId) {
        Usuario u = usuarioRepository.findById(usuarioId)
                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado"));
        exigirPuedeGestionar(actor, u.getRol());
    }

    /**
     * Desactiva un usuario. No permite quedarse sin ningún DUENO activo (regla
     * portada del escritorio: nunca dejar el negocio sin dueño que pueda entrar).
     */
    @Transactional
    public void desactivar(Long id) {
        Usuario usuario = usuarioRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado"));
        if (usuario.getRol() == RolUsuario.DUENO && usuario.isActivo()) {
            long otrosDuenos = usuarioRepository.countByRolAndActivoTrue(RolUsuario.DUENO);
            if (otrosDuenos <= 1) {
                throw new IllegalStateException("No se puede desactivar al único dueño activo del negocio");
            }
        }
        usuario.setActivo(false);
        usuarioRepository.save(usuario);
        olvidarSesiones();
    }

    /**
     * Edita un usuario: nombre, y opcionalmente el PIN (cajero) o la contraseña (dueño/encargado).
     * No cambia el rol. El dueño/encargado edita a los suyos.
     */
    @Transactional
    public Usuario editar(Long id, String nombreCompleto, String pin, String password) {
        Usuario u = usuarioRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Usuario no encontrado"));
        if (u.isEsSoporte()) {
            throw new IllegalArgumentException("El usuario de Soporte Técnico no se edita; puedes desactivarlo.");
        }
        if (nombreCompleto != null && !nombreCompleto.trim().isEmpty()) {
            u.setNombreCompleto(nombreCompleto.trim());
        }
        if (u.getRol() == RolUsuario.CAJERO) {
            if (pin != null && !pin.trim().isEmpty()) {
                exigirPin(pin);
                u.setPinHash(passwordEncoder.encode(pin.trim()));
            }
        } else if (password != null && !password.trim().isEmpty()) {
            if (password.trim().length() < 8) {
                throw new IllegalArgumentException("La contraseña debe tener al menos 8 caracteres");
            }
            CuentaLogin cuenta = cuentaLoginRepository.findByUsuarioId(id)
                    .orElseThrow(() -> new IllegalArgumentException("Ese usuario no tiene cuenta de correo"));
            cuenta.setPasswordHash(passwordEncoder.encode(password.trim()));
            cuentaLoginRepository.save(cuenta);
        }
        return usuarioRepository.save(u);
    }

    /**
     * Borra (desactiva) un usuario: deja de salir en la lista y no puede entrar. También
     * desactiva su cuenta de correo. No permite quedarse sin ningún dueño activo.
     */
    @Transactional
    public void borrar(Long id) {
        desactivar(id);
        cuentaLoginRepository.findByUsuarioId(id).ifPresent(c -> { c.setActivo(false); cuentaLoginRepository.save(c); });
    }

    private void exigirTexto(String v, String msg) {
        if (v == null || v.trim().isEmpty()) {
            throw new IllegalArgumentException(msg);
        }
    }

    private void exigirPin(String pin) {
        // PIN rápido de EXACTAMENTE 4 dígitos: la pantalla de cobro lee 4 y entra sola.
        if (pin == null || !pin.trim().matches("\\d{4}")) {
            throw new IllegalArgumentException("El PIN debe ser de 4 dígitos");
        }
    }
}
