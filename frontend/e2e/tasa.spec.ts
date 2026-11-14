import { expect, test } from "@playwright/test";
import { ir, preparar, sesionDueno, type Estado } from "./mock";

test.use({ viewport: { width: 1366, height: 900 } });

const tasaHeader = (page: import("@playwright/test").Page) => page.getByLabel("Tasa del dólar");

test("la tasa nueva del BCV se usa apenas se publica, o desde su fecha valor si el dueño lo elige", async ({ page }) => {
  const st = { turnoAbierto: false, tasa: 915, tasaVigente: 912 } as Estado;
  await preparar(page, st, { "kioskpos.sesion": sesionDueno });
  await ir(page);
  await expect(tasaHeader(page)).toContainText("Bs 915");

  await page.getByRole("button", { name: /^Config/ }).first().click();
  const grupo = page.getByRole("group", { name: "Cuándo usar la tasa nueva" });
  await expect(grupo.getByRole("button", { name: "Apenas el BCV la publica" })).toHaveClass(/on/);
  await expect(page.locator(".cfg-pub")).toContainText("la que rige hoy es del");

  await grupo.getByRole("button", { name: "Desde su fecha valor" }).click();
  await expect.poll(() => st.puts?.at(-1)?.tasaPublicacion).toBe("FECHA_VALOR");
  await expect(tasaHeader(page)).toContainText("Bs 912");
});

test("si la tasa del BCV no se ha podido actualizar, la caja avisa", async ({ page }) => {
  await preparar(page, { turnoAbierto: false, tasaVieja: true } as Estado, { "kioskpos.sesion": sesionDueno });
  await ir(page);
  await expect(page.locator(".aviso-tasa.vieja")).toContainText("No se ha podido actualizar la tasa del BCV");
  await expect(tasaHeader(page)).toHaveClass(/tasa-vieja/);
});
