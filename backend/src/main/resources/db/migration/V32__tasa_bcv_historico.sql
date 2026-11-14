-- Tasa BCV guardada (sobrevive reinicios y deja el histórico por fecha valor). Global: sin negocio_id ni RLS.
CREATE TABLE tasas_bcv (
    fecha_valor    DATE PRIMARY KEY,
    usd            NUMERIC(18, 8) NOT NULL CHECK (usd > 0),
    fuente         VARCHAR(20)    NOT NULL,
    actualizado_at TIMESTAMPTZ    NOT NULL DEFAULT now()
);

-- Con qué tasa cobra el negocio cuando el BCV publica la del siguiente día hábil:
-- PUBLICADA = apenas sale (lo usual en las bodegas), FECHA_VALOR = desde el día que rige.
ALTER TABLE negocios ADD COLUMN tasa_publicacion VARCHAR(12) NOT NULL DEFAULT 'PUBLICADA';
