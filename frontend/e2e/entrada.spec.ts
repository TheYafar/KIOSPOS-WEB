import { expect, test, type BrowserContext, type Page } from "@playwright/test";
import { ir, preparar, sesionDueno, type Estado } from "./mock";

test.use({ viewport: { width: 1366, height: 900 } });

// Un JWT de mentira con su "exp" (el servidor lo firma; la app solo lee la fecha).
const jwt = (expSeg: number) => "h." + Buffer.from(JSON.stringify({ exp: expSeg })).toString("base64url") + ".f";

async function conLoginDueno(page: Page) {
  await page.route("**/api/auth/login-dueno", (r) => r.fulfill({ json: { token: jwt(Math.floor(Date.now() / 1000) + 3600), rol: "DUENO", usuarioId: 1, negocioId: 1, cajaId: null, nombreCompleto: "ingri" } }));
}

/** "Cierra el navegador" y lo abre de nuevo: otra pestaña sin su sessionStorage, con el localStorage del equipo. */
async function reabrir(ctx: BrowserContext, page: Page, st: Estado): Promise<Page> {
  const ls = await page.evaluate(() => ({ ...localStorage }));
  await page.close();
  const p2 = await ctx.newPage();
  await preparar(p2, st, ls);
  await ir(p2);
  return p2;
}

const SIN_CAJA = { "kioskpos.cajaToken": "" };

test("sin marcar 'Mantener la sesión abierta', al volver a abrir pide entrar", async ({ page, context }) => {
  const st: Estado = { turnoAbierto: false };
  await preparar(page, st, SIN_CAJA);
  await conLoginDueno(page);
  await ir(page);
  await expect(page.getByLabel(/Mantener la sesión abierta/)).not.toBeChecked();
  await page.getByLabel("Correo").fill("dueno@bodega.com");
  await page.getByLabel("Contraseña").fill("clave-123");
  await page.locator("button.btn.primary", { hasText: "Entrar" }).click();
  await expect(page.getByText("Buenas", { exact: false }).first()).toBeVisible();
  await expect(page.locator(".hdr h1")).toContainText("ingri");

  const p2 = await reabrir(context, page, st);
  await expect(p2.getByLabel("Correo")).toBeVisible();
  await expect(p2.locator(".hdr")).toHaveCount(0);
});

test("marcando 'Mantener la sesión abierta en este equipo', sigue adentro al volver", async ({ page, context }) => {
  const st: Estado = { turnoAbierto: false };
  await preparar(page, st, SIN_CAJA);
  await conLoginDueno(page);
  await ir(page);
  await page.getByLabel("Correo").fill("dueno@bodega.com");
  await page.getByLabel("Contraseña").fill("clave-123");
  await page.getByLabel(/Mantener la sesión abierta/).check();
  await page.locator("button.btn.primary", { hasText: "Entrar" }).click();
  await expect(page.locator(".hdr h1")).toContainText("ingri");

  const p2 = await reabrir(context, page, st);
  await expect(p2.locator(".hdr h1")).toContainText("ingri");
  // La próxima vez la casilla ya viene marcada en este equipo.
});

test("una sesión guardada que el servidor ya no acepta lleva a entrar (no abre la app)", async ({ page }) => {
  const st: Estado = { turnoAbierto: false };
  await preparar(page, st, { ...SIN_CAJA, "kioskpos.sesion": sesionDueno });
  await page.route("**/api/sesion", (r) => r.fulfill({ status: 401, json: { error: "Entra otra vez." } }));
  await ir(page);
  await expect(page.getByLabel("Correo")).toBeVisible();
  await expect(page.getByRole("alert")).toContainText("Tu sesión venció");
  await expect(page.locator(".hdr")).toHaveCount(0);
});

test("una sesión con el token vencido no se abre", async ({ page }) => {
  const st: Estado = { turnoAbierto: false };
  await preparar(page, st, { ...SIN_CAJA, "kioskpos.sesion": { ...sesionDueno, token: jwt(Math.floor(Date.now() / 1000) - 60) } });
  await ir(page);
  await expect(page.getByLabel("Correo")).toBeVisible();
  await expect(page.locator(".hdr")).toHaveCount(0);
});

test("la demo no se vuelve a abrir sola en la próxima visita", async ({ page, context }) => {
  const st: Estado = { turnoAbierto: false };
  await preparar(page, st, SIN_CAJA);
  await ir(page);
  await page.getByRole("button", { name: "Ver la demo" }).click();
  await expect(page.locator(".demo-b").first()).toBeVisible();
  const p2 = await reabrir(context, page, st);
  await expect(p2.getByRole("button", { name: "Ver la demo" })).toBeVisible();
  await expect(p2.locator(".hdr")).toHaveCount(0);
});
