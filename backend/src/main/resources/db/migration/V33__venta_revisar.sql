-- Ventas que llegaron de la cola sin internet con algo raro (precio menor al del catálogo,
-- tasa que no es la de ese día, stock en negativo, llegó días después). El dueño las revisa.
ALTER TABLE ventas ADD COLUMN revisar VARCHAR(400);
ALTER TABLE ventas ADD COLUMN revisada BOOLEAN NOT NULL DEFAULT false;
CREATE INDEX ix_ventas_revisar ON ventas (negocio_id) WHERE revisar IS NOT NULL AND revisada = false;
