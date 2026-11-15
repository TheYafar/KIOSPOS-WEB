package com.kioskpos.web.seguridad;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Cifra en reposo datos sensibles chicos (hoy: el secreto TOTP del super admin) con AES-256-GCM.
 * Formato guardado: {@code v1:} + Base64(iv de 12 bytes + texto cifrado + etiqueta).
 *
 * <p>La clave sale de {@code KIOSKPOS_CIFRADO_CLAVE} (cualquier texto largo; se pasa por SHA-256).
 * Si no se define, se deriva del secreto JWT con un prefijo propio (funciona, pero rotar el JWT
 * obligaría a configurar de nuevo la 2FA: por eso conviene definirla aparte).
 * Un valor sin {@code v1:} es de antes (texto plano) y se lee tal cual.
 */
@Service
public class CifradoService {

    private static final Logger log = LoggerFactory.getLogger(CifradoService.class);
    static final String PREFIJO = "v1:";
    private static final SecureRandom AZAR = new SecureRandom();

    private final SecretKeySpec clave;

    public CifradoService(@Value("${kioskpos.cifrado.clave:}") String claveTexto,
                          @Value("${kioskpos.jwt.secret}") String jwtSecret) {
        String base = claveTexto == null || claveTexto.isBlank() ? "kioskpos-cifrado:" + jwtSecret : claveTexto;
        if (claveTexto == null || claveTexto.isBlank()) {
            log.warn("KIOSKPOS_CIFRADO_CLAVE no está definida: el cifrado en reposo usa una clave derivada del secreto JWT.");
        }
        this.clave = new SecretKeySpec(sha256(base), "AES");
    }

    public String cifrar(String texto) {
        if (texto == null) return null;
        try {
            byte[] iv = new byte[12];
            AZAR.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, clave, new GCMParameterSpec(128, iv));
            byte[] ct = c.doFinal(texto.getBytes(StandardCharsets.UTF_8));
            byte[] todo = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, todo, 0, iv.length);
            System.arraycopy(ct, 0, todo, iv.length, ct.length);
            return PREFIJO + Base64.getEncoder().encodeToString(todo);
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo cifrar", e);
        }
    }

    public String descifrar(String guardado) {
        if (guardado == null || !esCifrado(guardado)) return guardado; // null o texto plano de antes
        try {
            byte[] todo = Base64.getDecoder().decode(guardado.substring(PREFIJO.length()));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, clave, new GCMParameterSpec(128, todo, 0, 12));
            return new String(c.doFinal(todo, 12, todo.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo descifrar (¿cambió KIOSKPOS_CIFRADO_CLAVE?)", e);
        }
    }

    public static boolean esCifrado(String v) {
        return v != null && v.startsWith(PREFIJO);
    }

    private static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
