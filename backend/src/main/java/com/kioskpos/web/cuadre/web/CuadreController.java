package com.kioskpos.web.cuadre.web;

import com.kioskpos.web.auth.security.KioskPrincipal;
import com.kioskpos.web.cuadre.CuadreService;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Cuadre de caja. Abrir y cerrar turno los hace la caja (JWT con cajaId).
 */
@RestController
@RequestMapping("/api/cuadre")
public class CuadreController {

    private final CuadreService cuadreService;
    private final com.kioskpos.web.cuadre.MovimientoCajaService movimientoCajaService;

    public CuadreController(CuadreService cuadreService,
                            com.kioskpos.web.cuadre.MovimientoCajaService movimientoCajaService) {
        this.cuadreService = cuadreService;
        this.movimientoCajaService = movimientoCajaService;
    }

    /** Gasto, retiro, ingreso o avance de efectivo en el turno abierto de ESTA caja. */
    @PostMapping("/movimientos")
    public com.kioskpos.web.cuadre.MovimientoCaja registrarMovimiento(@AuthenticationPrincipal KioskPrincipal principal,
                                                                     @RequestBody com.kioskpos.web.cuadre.MovimientoCajaService.Nuevo req) {
        exigirCaja(principal);
        return movimientoCajaService.registrar(principal, req);
    }

    @GetMapping("/turnos/{id}/movimientos")
    public java.util.List<com.kioskpos.web.cuadre.MovimientoCaja> movimientos(@AuthenticationPrincipal KioskPrincipal principal,
                                                                         @PathVariable Long id) {
        cuadreService.exigirTurnoDe(id, principal);
        return movimientoCajaService.delTurno(id);
    }

    @PostMapping("/movimientos/{id}/anular")
    public com.kioskpos.web.cuadre.MovimientoCaja anularMovimiento(@AuthenticationPrincipal KioskPrincipal principal,
                                                                  @PathVariable Long id) {
        exigirCaja(principal);
        return movimientoCajaService.anular(id, principal);
    }

    /** Apertura de turno con el fondo (base) de la gaveta. */
    @PostMapping("/abrir")
    public CuadreService.Resumen abrir(@AuthenticationPrincipal KioskPrincipal principal,
                                       @RequestBody AbrirRequest req) {
        exigirCaja(principal);
        var turno = cuadreService.abrir(principal.cajaId(), principal.usuarioId(),
                req.fondoUsd(), req.fondoBs());
        return cuadreService.resumen(turno.getId());
    }

    /** Turno abierto de ESTA caja (204 si la caja está cerrada). */
    @GetMapping("/actual")
    public ResponseEntity<CuadreService.Resumen> actual(@AuthenticationPrincipal KioskPrincipal principal) {
        exigirCaja(principal);
        return cuadreService.turnoAbierto(principal.cajaId())
                .map(t -> ResponseEntity.ok(cuadreService.resumen(t.getId())))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** Resumen vivo del turno (lo esperado en gaveta hasta ahora). */
    @GetMapping("/turnos/{id}")
    public CuadreService.Resumen resumen(@AuthenticationPrincipal KioskPrincipal principal, @PathVariable Long id) {
        cuadreService.exigirTurnoDe(id, principal);
        return cuadreService.resumen(id);
    }

    /** Cierre simple: se cuenta el efectivo y se compara con lo esperado. */
    @PostMapping("/turnos/{id}/cerrar")
    public CuadreService.Resumen cerrar(@AuthenticationPrincipal KioskPrincipal principal,
                                        @PathVariable Long id, @RequestBody CerrarRequest req) {
        cuadreService.exigirTurnoDe(id, principal);
        return cuadreService.cerrarSimple(id, req.declaradoUsd(), req.declaradoBs(),
                req.arqueoDetalle(), req.observaciones());
    }

    private void exigirCaja(KioskPrincipal principal) {
        if (principal == null || principal.cajaId() == null) {
            throw new IllegalArgumentException("Solo una caja puede abrir o cerrar turno");
        }
    }

    public record AbrirRequest(@NotNull BigDecimal fondoUsd, @NotNull BigDecimal fondoBs) {
    }

    public record CerrarRequest(@NotNull BigDecimal declaradoUsd, @NotNull BigDecimal declaradoBs,
                                String arqueoDetalle, String observaciones) {
    }
}
