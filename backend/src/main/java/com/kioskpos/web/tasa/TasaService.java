package com.kioskpos.web.tasa;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Tasa BCV del dólar. El servidor la lee él mismo y la caja la consume por GET /api/tasa.
 *
 * <ul>
 *   <li><b>Fuente principal:</b> la página del BCV (bcv.org.ve), que trae el USD y su
 *       <i>fecha valor</i>. El BCV publica en la tarde la tasa del siguiente día hábil.</li>
 *   <li><b>Respaldo:</b> dolarapi (ve.dolarapi.com), que cambia recién en la fecha valor.</li>
 *   <li>Se guarda en {@code tasas_bcv} por fecha valor: sobrevive reinicios y queda el histórico.</li>
 *   <li>Dos tasas: la <b>publicada</b> (la más nueva, aunque rija mañana) y la <b>vigente</b>
 *       (la de fecha valor &le; hoy). Cada negocio elige con cuál cobra.</li>
 *   <li>Se revisa cada {@code kioskpos.tasa.refresco-minutos} (15) en segundo plano; una venta
 *       nunca espera a la red. Un salto de más de {@link #SALTO_MAXIMO_PCT}% se rechaza (dato malo).</li>
 *   <li>La tasa se redondea HACIA ARRIBA al bolívar entero (914,02 -> 915).</li>
 * </ul>
 */
@Service
public class TasaService {

    private static final Logger log = LoggerFactory.getLogger(TasaService.class);
    static final ZoneId CARACAS = ZoneId.of("America/Caracas");

    /** Tras un intento fallido, esperar esto antes de reintentar. */
    static final Duration ESPERA_TRAS_FALLO = Duration.ofMinutes(5);
    /** Un cambio mayor a esto contra la última conocida se toma como dato malo y se ignora. */
    static final BigDecimal SALTO_MAXIMO_PCT = new BigDecimal("25");

    private final String urlRespaldo;
    private final String urlBcv;
    private final Duration refresco;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final ObjectMapper json = new ObjectMapper();
    private final AtomicBoolean refrescando = new AtomicBoolean(false);

    private TasaBcvRepository repo;

    /** Lectura de una fuente: monto exacto y su fecha valor. */
    record Lectura(BigDecimal usd, LocalDate fechaValor, String fuente) {
    }

    private volatile List<Lectura> conocidas = List.of(); // más nueva primero
    private volatile boolean cargadas;
    private volatile Instant revisado;      // último intento exitoso contra una fuente
    private volatile Instant ultimoIntento;  // para no martillar las fuentes si están caídas
    private final Instant inicio = Instant.now(); // recién arrancado aún no se ha revisado: no es "vieja"

    public TasaService(
            @Value("${kioskpos.tasa.url:https://ve.dolarapi.com/v1/dolares/oficial}") String urlRespaldo,
            @Value("${kioskpos.tasa.url-bcv:https://www.bcv.org.ve/}") String urlBcv,
            @Value("${kioskpos.tasa.refresco-minutos:15}") long refrescoMinutos) {
        this.urlRespaldo = urlRespaldo;
        this.urlBcv = urlBcv;
        this.refresco = Duration.ofMinutes(Math.max(1, refrescoMinutos));
    }

    @Autowired(required = false)
    void setRepo(TasaBcvRepository repo) {
        this.repo = repo;
    }

    // ------------------------------------------------------------------ consulta

    /** Respuesta de GET /api/tasa. */
    public Map<String, Object> actual() {
        asegurarFresca();
        Lectura pub = publicada();
        Lectura vig = vigente();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bs", redondear(pub));               // la más nueva (apenas la publica el BCV)
        m.put("bsVigente", redondear(vig));        // la que rige hoy por fecha valor
        m.put("exacta", pub == null ? null : pub.usd());
        m.put("fechaValor", pub == null ? null : pub.fechaValor().toString());
        m.put("fechaValorVigente", vig == null ? null : vig.fechaValor().toString());
        m.put("fuente", pub == null ? "BCV" : pub.fuente());
        m.put("fechaFuente", pub == null ? null : pub.fechaValor().toString());
        m.put("actualizado", revisado == null ? null : revisado.toString());
        m.put("desactualizada", desactualizada());
        return m;
    }

    /** Tasa BCV más nueva (redondeada), o null si nunca se pudo traer. */
    public Integer bcv() {
        return bcv(true);
    }

    /** alPublicarse=true: la más nueva; false: la que rige hoy por fecha valor. */
    public Integer bcv(boolean alPublicarse) {
        asegurarFresca();
        return redondear(alPublicarse ? publicada() : vigente());
    }

    /** ¿Hace rato que ninguna fuente responde, o la tasa vigente es de hace muchos días? */
    public boolean desactualizada() {
        Lectura vig = vigente();
        if (vig == null) return true;
        Instant desde = revisado != null ? revisado : inicio;
        boolean sinRespuesta = Duration.between(desde, Instant.now()).toHours() >= 24;
        // 4 días cubre un fin de semana largo con feriado.
        boolean vieja = vig.fechaValor().isBefore(hoy().minusDays(4));
        return sinRespuesta || vieja;
    }

    Lectura publicada() {
        cargar();
        List<Lectura> l = conocidas;
        return l.isEmpty() ? null : l.get(0);
    }

    Lectura vigente() {
        cargar();
        LocalDate hoy = hoy();
        return conocidas.stream().filter(x -> !x.fechaValor().isAfter(hoy)).findFirst()
                .orElse(publicada()); // sin ninguna anterior, la única que hay
    }

    /** BCV (redondeadas) con fecha valor entre 4 días antes y 1 después del día dado. */
    public List<Integer> bcvAlrededorDe(LocalDate dia) {
        cargar();
        return conocidas.stream()
                .filter(x -> !x.fechaValor().isBefore(dia.minusDays(4)) && !x.fechaValor().isAfter(dia.plusDays(1)))
                .map(TasaService::redondear).filter(java.util.Objects::nonNull).distinct().toList();
    }

    static Integer redondear(Lectura l) {
        if (l == null || l.usd() == null || l.usd().signum() <= 0) return null;
        return l.usd().setScale(0, RoundingMode.CEILING).intValueExact();
    }

    static LocalDate hoy() {
        return LocalDate.now(CARACAS);
    }

    // ------------------------------------------------------------------ refresco

    private void asegurarFresca() {
        cargar();
        Instant ahora = Instant.now();
        if (revisado != null && Duration.between(revisado, ahora).compareTo(refresco) < 0) {
            return;
        }
        Instant ult = ultimoIntento;
        if (ult != null && Duration.between(ult, ahora).compareTo(ESPERA_TRAS_FALLO) < 0) {
            return;
        }
        if (conocidas.isEmpty()) {
            refrescar(); // la primera vez sí espera: no hay ninguna tasa
        } else {
            CompletableFuture.runAsync(this::refrescar);
        }
    }

    /** Carga desde la base las últimas tasas guardadas (una vez). */
    private void cargar() {
        if (cargadas || repo == null) return;
        try {
            conocidas = repo.findTop10ByOrderByFechaValorDesc().stream()
                    .map(t -> new Lectura(t.getUsd(), t.getFechaValor(), t.getFuente())).toList();
        } catch (Exception e) {
            log.warn("Tasa BCV: no se pudo leer el histórico ({})", e.toString());
        }
        cargadas = true;
    }

    /** Lee el BCV (o el respaldo) y guarda lo nuevo. No lanza: ante fallo, conserva la última. */
    public void refrescar() {
        if (!refrescando.compareAndSet(false, true)) {
            return;
        }
        ultimoIntento = Instant.now();
        try {
            Lectura l = leerBcv();
            if (l == null) l = leerRespaldo();
            if (l == null) return;
            revisado = Instant.now();
            aceptar(l);
        } finally {
            refrescando.set(false);
        }
    }

    /** Guarda la lectura si es razonable. Devuelve false si se descartó por salto absurdo. */
    synchronized boolean aceptar(Lectura l) {
        Lectura ultima = conocidas.isEmpty() ? null : conocidas.get(0);
        if (ultima != null && saltoAbsurdo(ultima.usd(), l.usd())) {
            log.warn("Tasa BCV: se ignora {} de {} (la última era {}: cambio de más de {}%)",
                    l.usd(), l.fuente(), ultima.usd(), SALTO_MAXIMO_PCT);
            return false;
        }
        boolean igual = conocidas.stream().anyMatch(x -> x.fechaValor().equals(l.fechaValor())
                && x.usd().compareTo(l.usd()) == 0);
        if (igual) return true;
        java.util.ArrayList<Lectura> nueva = new java.util.ArrayList<>(conocidas);
        nueva.removeIf(x -> x.fechaValor().equals(l.fechaValor()));
        nueva.add(l);
        nueva.sort((a, b) -> b.fechaValor().compareTo(a.fechaValor()));
        conocidas = List.copyOf(nueva.subList(0, Math.min(10, nueva.size())));
        guardar(l);
        log.info("Tasa BCV: {} Bs (fecha valor {}, {})", l.usd(), l.fechaValor(), l.fuente());
        return true;
    }

    static boolean saltoAbsurdo(BigDecimal antes, BigDecimal ahora) {
        if (antes == null || antes.signum() <= 0) return false;
        BigDecimal pct = ahora.subtract(antes).abs().multiply(BigDecimal.valueOf(100))
                .divide(antes, 4, RoundingMode.HALF_UP);
        return pct.compareTo(SALTO_MAXIMO_PCT) > 0;
    }

    private void guardar(Lectura l) {
        if (repo == null) return;
        try {
            TasaBcv t = repo.findById(l.fechaValor()).orElseGet(TasaBcv::new);
            t.setFechaValor(l.fechaValor());
            t.setUsd(l.usd());
            t.setFuente(l.fuente());
            t.setActualizadoAt(Instant.now());
            repo.save(t);
        } catch (Exception e) {
            log.warn("Tasa BCV: no se pudo guardar ({})", e.toString());
        }
    }

    private String get(String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", "Mozilla/5.0 (KioskPOS)")
                .GET().build();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() / 100 != 2) {
            throw new IllegalStateException("HTTP " + resp.statusCode());
        }
        return resp.body();
    }

    private Lectura leerBcv() {
        try {
            Lectura l = desdeHtmlBcv(get(urlBcv));
            if (l == null) log.warn("Tasa BCV: no se encontró el USD en la página del BCV");
            return l;
        } catch (Exception e) {
            log.warn("Tasa BCV: la página del BCV no respondió ({}); se usa el respaldo", e.toString());
            return null;
        }
    }

    private Lectura leerRespaldo() {
        try {
            Lectura l = desdeJsonRespaldo(json.readTree(get(urlRespaldo)));
            if (l == null) log.warn("Tasa BCV: respuesta inválida del respaldo");
            return l;
        } catch (Exception e) {
            log.warn("Tasa BCV: el respaldo tampoco respondió ({}), se mantiene la última", e.toString());
            return null;
        }
    }

    // ------------------------------------------------------------------ lectura de las fuentes (puras, con pruebas)

    private static final Pattern NUMERO = Pattern.compile("<strong>\\s*([0-9.]+,[0-9]+)\\s*</strong>");
    private static final Pattern FECHA_ISO = Pattern.compile("content=\"(\\d{4}-\\d{2}-\\d{2})");
    private static final Pattern FECHA_TEXTO = Pattern.compile(
            "(\\d{1,2})\\s+(enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|octubre|noviembre|diciembre)\\s+(\\d{4})",
            Pattern.CASE_INSENSITIVE);
    private static final List<String> MESES = List.of("enero", "febrero", "marzo", "abril", "mayo", "junio",
            "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre");

    /** Lee el USD (bloque id="dolar") y la "Fecha Valor" de la página principal del BCV. */
    static Lectura desdeHtmlBcv(String html) {
        if (html == null) return null;
        int i = html.indexOf("id=\"dolar\"");
        if (i < 0) return null;
        Matcher m = NUMERO.matcher(html);
        if (!m.find(i)) return null;
        BigDecimal usd;
        try {
            usd = new BigDecimal(m.group(1).replace(".", "").replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
        if (usd.signum() <= 0) return null;
        int f = html.indexOf("Fecha Valor", i);
        if (f < 0) return null;
        String resto = html.substring(f, Math.min(html.length(), f + 600));
        LocalDate fecha = null;
        Matcher iso = FECHA_ISO.matcher(resto);
        if (iso.find()) {
            fecha = LocalDate.parse(iso.group(1));
        } else {
            Matcher t = FECHA_TEXTO.matcher(resto);
            if (t.find()) {
                fecha = LocalDate.of(Integer.parseInt(t.group(3)),
                        MESES.indexOf(t.group(2).toLowerCase(Locale.ROOT)) + 1, Integer.parseInt(t.group(1)));
            }
        }
        return fecha == null ? null : new Lectura(usd, fecha, "BCV");
    }

    /** dolarapi: {"promedio": 911.6243, "fechaActualizacion": "2026-11-13T00:00:00-04:00"}. */
    static Lectura desdeJsonRespaldo(JsonNode n) {
        if (n == null) return null;
        double promedio = n.path("promedio").asDouble(0);
        if (!(promedio > 0)) return null;
        LocalDate fecha = hoy();
        String f = n.path("fechaActualizacion").asText("");
        try {
            if (!f.isBlank()) fecha = OffsetDateTime.parse(f).atZoneSameInstant(CARACAS).toLocalDate();
        } catch (Exception e) {
            // sin fecha legible: se toma hoy
        }
        return new Lectura(BigDecimal.valueOf(promedio), fecha, "DOLARAPI");
    }

    /** 'promedio' redondeado HACIA ARRIBA al Bs entero (896,12 -> 897). Se mantiene por compatibilidad. */
    static Integer tasaDesdeJson(JsonNode n) {
        Lectura l = desdeJsonRespaldo(n);
        return l == null ? null : redondear(l);
    }
}
