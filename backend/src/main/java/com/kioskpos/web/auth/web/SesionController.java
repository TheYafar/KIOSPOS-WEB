package com.kioskpos.web.auth.web;

import com.kioskpos.web.auth.security.KioskPrincipal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * ¿La sesión guardada en el equipo sigue valiendo? La PWA lo pregunta al abrirse antes de entrar
 * directo a la app: token vencido, usuario o caja eliminados, o demo borrada → 401 y pide entrar.
 * (El filtro JWT ya hace esas revisiones; aquí solo se responde quién es.)
 */
@RestController
public class SesionController {

    @GetMapping("/api/sesion")
    public ResponseEntity<Map<String, Object>> sesion(@AuthenticationPrincipal KioskPrincipal p) {
        if (p == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Entra otra vez."));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("usuarioId", p.usuarioId());
        m.put("negocioId", p.negocioId());
        m.put("rol", p.rol().name());
        m.put("cajaId", p.cajaId());
        return ResponseEntity.ok(m);
    }
}
