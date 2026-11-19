package com.kioskpos.web.auth.web;

import com.kioskpos.web.auth.RolUsuario;
import com.kioskpos.web.auth.Usuario;
import com.kioskpos.web.auth.UsuarioService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/usuarios")
public class UsuarioController {

    private final UsuarioService usuarioService;

    public UsuarioController(UsuarioService usuarioService) {
        this.usuarioService = usuarioService;
    }

    @PostMapping
    public UsuarioResponse crear(@org.springframework.security.core.annotation.AuthenticationPrincipal com.kioskpos.web.auth.security.KioskPrincipal actor,
                                 @RequestBody CrearUsuarioRequest req) {
        if (req.rol() == RolUsuario.SOPORTE || req.rol() == RolUsuario.SUPER_ADMIN) {
            throw new IllegalArgumentException("Ese tipo de usuario no se crea desde aquí");
        }
        usuarioService.exigirPuedeGestionar(actor, req.rol());
        Usuario u = req.rol() == RolUsuario.CAJERO
                ? usuarioService.crearCajero(req.nombreCompleto(), req.pin())
                : usuarioService.crearConCorreo(req.nombreCompleto(), req.rol(), req.email(), req.password());
        return UsuarioResponse.de(u);
    }

    @GetMapping
    public List<UsuarioResponse> listar() {
        return usuarioService.listar().stream().map(UsuarioResponse::de).toList();
    }

    @PutMapping("/{id}")
    public UsuarioResponse editar(@org.springframework.security.core.annotation.AuthenticationPrincipal com.kioskpos.web.auth.security.KioskPrincipal actor,
                                  @PathVariable Long id, @RequestBody EditarUsuarioRequest req) {
        usuarioService.exigirPuedeGestionar(actor, id);
        return UsuarioResponse.de(usuarioService.editar(id, req.nombreCompleto(), req.pin(), req.password()));
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> borrar(@org.springframework.security.core.annotation.AuthenticationPrincipal com.kioskpos.web.auth.security.KioskPrincipal actor,
                                      @PathVariable Long id) {
        if (actor != null && id.equals(actor.usuarioId())) {
            throw new IllegalArgumentException("No puedes eliminar tu propio usuario");
        }
        usuarioService.exigirPuedeGestionar(actor, id);
        usuarioService.borrar(id);
        return Map.of("borrado", true);
    }

    public record CrearUsuarioRequest(
            @NotNull RolUsuario rol,
            @NotBlank String nombreCompleto,
            String email,
            String password,
            String pin) {
    }

    public record EditarUsuarioRequest(String nombreCompleto, String password, String pin) {
    }

    public record UsuarioResponse(Long id, String nombreCompleto, RolUsuario rol,
                                  boolean activo, boolean esSoporte) {
        static UsuarioResponse de(Usuario u) {
            return new UsuarioResponse(u.getId(), u.getNombreCompleto(), u.getRol(),
                    u.isActivo(), u.isEsSoporte());
        }
    }
}
