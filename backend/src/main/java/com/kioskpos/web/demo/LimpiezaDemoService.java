package com.kioskpos.web.demo;

import com.kioskpos.web.tenant.NegocioContext;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Borra las bodegas de muestra ("Ver la demo") vencidas. Sus sesiones duran 24 h; pasado
 * {@code kioskpos.demo.borrar-tras-horas} (48) ya nadie puede entrar y solo ocupan espacio.
 *
 * <p>Cada demo se borra en su propia transacción con el NegocioContext de ESA demo: RLS deja
 * tocar solo sus filas, y solo se borran negocios marcados {@code es_demo = true}. Las tablas se
 * vacían de hijas a padres (todas las llaves foráneas son RESTRICT).
 */
@Service
public class LimpiezaDemoService {

    private static final Logger log = LoggerFactory.getLogger(LimpiezaDemoService.class);

    /** De hijas a padres. Las tablas con negocio_id que no estén aquí se borran antes (hojas nuevas). */
    static final List<String> ORDEN = List.of(
            "devolucion_reembolsos", "devolucion_detalles", "devoluciones",
            "movimientos_cliente", "pagos_nomina", "recargas", "cierres_punto", "movimientos_caja",
            "pagos_venta", "detalle_ventas", "ventas", "turnos",
            "compra_abonos", "compra_fotos", "compra_detalles", "compras", "proveedores",
            "producto_presentaciones", "movimientos_inventario", "productos", "categorias",
            "clientes", "contabilidad_docs", "caja_tokens", "cajas", "cuentas_login", "usuarios",
            "locales", "pagos");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Duration vida;

    public LimpiezaDemoService(JdbcTemplate jdbc, PlatformTransactionManager tm,
                               @Value("${kioskpos.demo.borrar-tras-horas:48}") long horas) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(tm);
        this.vida = Duration.ofHours(Math.max(25, horas)); // nunca antes de que venza su sesión de 24 h
    }

    /** Cada 6 horas (y 10 min después de arrancar). */
    @Scheduled(initialDelayString = "${kioskpos.demo.limpieza-inicio:PT10M}", fixedDelayString = "PT6H")
    public void programada() {
        try {
            int n = borrarVencidas(200);
            if (n > 0) log.info("Demos vencidas borradas: {}", n);
        } catch (Exception e) {
            log.warn("No se pudieron borrar las demos vencidas ({})", e.toString());
        }
    }

    /** Borra hasta {@code max} demos creadas hace más de la vida configurada. Devuelve cuántas. */
    public int borrarVencidas(int max) {
        Instant corte = Instant.now().minus(vida);
        // negocios no tiene RLS por negocio_id (es la tabla raíz): se lee sin contexto.
        List<Long> ids = jdbc.queryForList(
                "SELECT id FROM negocios WHERE es_demo = true AND created_at < ? ORDER BY id LIMIT ?",
                Long.class, java.sql.Timestamp.from(corte), max);
        List<String> tablas = ordenTablas();
        int borradas = 0;
        for (Long id : ids) {
            try {
                borrarUna(id, tablas);
                borradas++;
            } catch (Exception e) {
                log.warn("No se pudo borrar la demo {} ({})", id, e.toString());
            }
        }
        return borradas;
    }

    private void borrarUna(Long negocioId, List<String> tablas) {
        try {
            NegocioContext.set(negocioId);
            tx.executeWithoutResult(s -> {
                // Seguro: si por error no fuera demo, no se toca nada.
                Boolean demo = jdbc.queryForObject("SELECT es_demo FROM negocios WHERE id = ?", Boolean.class, negocioId);
                if (!Boolean.TRUE.equals(demo)) {
                    throw new IllegalStateException("el negocio " + negocioId + " no es una demo");
                }
                for (String t : tablas) {
                    jdbc.update("DELETE FROM " + t + " WHERE negocio_id = ?", negocioId);
                }
                jdbc.update("DELETE FROM negocios WHERE id = ? AND es_demo = true", negocioId);
            });
        } finally {
            NegocioContext.clear();
        }
    }

    /** Tablas con negocio_id: primero las que no conocemos (hojas nuevas), luego ORDEN. */
    List<String> ordenTablas() {
        Set<String> conNegocio = Set.copyOf(jdbc.queryForList(
                "SELECT table_name FROM information_schema.columns WHERE table_schema = current_schema() "
                        + "AND column_name = 'negocio_id'", String.class));
        java.util.ArrayList<String> l = new java.util.ArrayList<>();
        conNegocio.stream().filter(t -> !ORDEN.contains(t)).sorted().forEach(l::add);
        ORDEN.stream().filter(conNegocio::contains).forEach(l::add);
        // Solo nombres reales del catálogo (nunca texto de afuera) van al DELETE.
        l.removeIf(t -> !t.matches("[a-z_]+"));
        return l;
    }
}
