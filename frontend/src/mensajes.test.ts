import { describe, expect, it } from "vitest";
import { mensajeServidor } from "./api";

describe("mensajes de error para la persona", () => {
  it("usa el mensaje del servidor cuando es nuestro (en español)", () => {
    expect(mensajeServidor(400, "Stock insuficiente de 'Harina PAN'")).toBe("Stock insuficiente de 'Harina PAN'");
  });
  it("cambia los textos en inglés de Spring por uno claro", () => {
    expect(mensajeServidor(500, "Internal Server Error")).toMatch(/Algo falló en el servidor/);
    expect(mensajeServidor(400, "Bad Request")).toBe("Revisa los datos e intenta de nuevo.");
    expect(mensajeServidor(403)).toBe("No tienes permiso para hacer esto.");
    expect(mensajeServidor(502)).toMatch(/no responde/);
  });
});
