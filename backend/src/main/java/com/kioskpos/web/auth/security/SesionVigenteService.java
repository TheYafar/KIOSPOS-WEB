package com.kioskpos.web.auth.security;

import com.kioskpos.web.auth.CajaRepository;
import com.kioskpos.web.auth.RolUsuario;
import com.kioskpos.web.auth.UsuarioRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * ¿La sesión (JWT) sigue valiendo? El token dura mucho (90 días), así que en cada petición
 * se revisa que el usuario siga activo y con el mismo rol, y que su caja (si entró por PIN)
 * no se haya eliminado. Un cajero eliminado queda fuera en menos de {@link #CACHE}.
 *
 * Se llama con el NegocioContext ya fijado, así la consulta pasa por RLS como cualquier otra.
 * Solo se recuerdan las respuestas por un rato corto para no consultar la base en cada petición.
 */
@Service
public class SesionVigenteService {

    static final Duration CACHE = Duration.ofSeconds(30);

    private final UsuarioRepository usuarios;
    private final CajaRepository cajas;
    private final TransactionTemplate tx;
    private final Map<String, Instant> vigentes = new ConcurrentHashMap<>();

    public SesionVigenteService(UsuarioRepository usuarios, CajaRepository cajas, PlatformTransactionManager tm) {
        this.usuarios = usuarios;
        this.cajas = cajas;
        this.tx = new TransactionTemplate(tm);
        this.tx.setReadOnly(true);
    }

    public boolean vigente(KioskPrincipal p) {
        if (p.rol() == RolUsuario.SUPER_ADMIN || p.negocioId() == null || p.usuarioId() == null) {
            return true; // el super admin no vive en un negocio (su login tiene su propia tabla)
        }
        String clave = p.negocioId() + ":" + p.usuarioId() + ":" + p.rol() + ":" + p.cajaId();
        Instant hasta = vigentes.get(clave);
        Instant ahora = Instant.now();
        if (hasta != null && hasta.isAfter(ahora)) {
            return true;
        }
        Boolean ok = tx.execute(s -> usuarios.findById(p.usuarioId())
                .filter(u -> u.isActivo() && u.getRol() == p.rol())
                .isPresent()
                && (p.cajaId() == null || cajas.findById(p.cajaId()).filter(c -> c.isActiva()).isPresent()));
        if (Boolean.TRUE.equals(ok)) {
            if (vigentes.size() > 20_000) vigentes.clear();
            vigentes.put(clave, ahora.plus(CACHE));
            return true;
        }
        vigentes.remove(clave);
        return false;
    }

    /** Al eliminar o editar un usuario/caja: que deje de valer ya, sin esperar el caché. */
    public void olvidar() {
        vigentes.clear();
    }
}
