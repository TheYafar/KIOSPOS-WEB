import { expect, test } from "@playwright/test";
import { ir, preparar, sesionDueno, type Estado } from "./mock";

test.use({ viewport: { width: 1366, height: 900 } });

test("el dueño ve en la campanita las ventas sin internet raras y las marca como revisadas", async ({ page }) => {
  const st = {
    turnoAbierto: false,
    avisos: {
      pagos: [], stock: [], pagosVencidos: 0, agotados: 0, bajos: 0,
      ventas: [{ ventaId: 77, numeroFactura: 31, fechaHora: "2026-11-12T15:00:00Z", cajaId: 1, totalUsd: 1.5,
        motivo: "Venta sin internet: Harina PAN a $0.50 (catálogo $1.20); llegó 3 días después de cobrarse" }],
    },
  } as Estado;
  await preparar(page, st, { "kioskpos.sesion": sesionDueno });
  await ir(page);
  await page.getByRole("button", { name: /^Avisos \(1\)/ }).click();
  const pop = page.getByRole("dialog", { name: "Avisos" });
  await expect(pop).toContainText("Ventas sin internet para revisar");
  await expect(pop).toContainText("N° 000031");
  await expect(pop).toContainText("Harina PAN a $0.50 (catálogo $1.20)");
  await pop.getByRole("button", { name: "Ya la revisé" }).click();
  await expect.poll(() => st.revisadas).toEqual([77]);
  await expect(pop).toContainText("Todo en orden");
});
