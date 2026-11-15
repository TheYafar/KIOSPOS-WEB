/**
 * Sesión del usuario y configuración de la caja, en localStorage. Hay dos niveles:
 *  - Caja (dispositivo): el token de la caja se configura UNA vez (lo da el dueño al
 *    registrar la caja) y es de larga vida.
 *  - Usuario: el JWT de sesión (cajero o dueño) que caduca; y el permiso de cobro,
 *    corto, que se renueva.
 */

export type Rol = "DUENO" | "ENCARGADO" | "CAJERO" | "SOPORTE" | "SUPER_ADMIN";

export interface Sesion {
  token: string;
  rol: Rol;
  usuarioId: number;
  negocioId: number;
  cajaId: number | null;
  nombre: string;
}

const S_KEY = "kioskpos.sesion";
const CAJA_KEY = "kioskpos.cajaToken";
const PERMISO_KEY = "kioskpos.permiso";
const TASA_KEY = "kioskpos.tasa";

function get<T>(key: string): T | null {
  try {
    const raw = localStorage.getItem(key);
    return raw ? (JSON.parse(raw) as T) : null;
  } catch {
    return null;
  }
}
function set(key: string, val: unknown): void {
  try {
    localStorage.setItem(key, JSON.stringify(val));
  } catch {
    /* modo privado */
  }
}
function del(key: string): void {
  try {
    localStorage.removeItem(key);
  } catch {
    /* ignorar */
  }
}

// ---- Sesión del usuario ----
// Dónde se guarda:
//  - Cajero en una caja registrada: localStorage (es el equipo de la bodega, sigue abierta).
//  - Dueño/encargado que marcó "Mantener la sesión abierta en este equipo": localStorage.
//  - Si no lo marcó, la demo y el super admin: sessionStorage → se cierra al cerrar el navegador
//    y la próxima vez que se abra la página pide entrar.
const RECORDAR_KEY = "kioskpos.recordar";

function getTemp<T>(key: string): T | null {
  try { const raw = sessionStorage.getItem(key); return raw ? (JSON.parse(raw) as T) : null; } catch { return null; }
}

/** ¿El JWT ya venció? (su "exp" lo firma el servidor; si no se puede leer, se deja que el servidor decida). */
export function tokenVencido(token: string, ahora = Date.now()): boolean {
  try {
    const p = token.split(".")[1];
    const json = JSON.parse(atob(p.replace(/-/g, "+").replace(/_/g, "/").padEnd(Math.ceil(p.length / 4) * 4, "=")));
    return typeof json.exp === "number" && json.exp * 1000 <= ahora;
  } catch { return false; }
}

export const getSesion = (): Sesion | null => {
  const s = get<Sesion>(S_KEY) ?? getTemp<Sesion>(S_KEY);
  if (s && (!s.token || tokenVencido(s.token))) { cerrarSesion(); return null; }
  return s;
};

/** recordar: true/false fuerza dónde se guarda; sin darlo, se usa la preferencia de este equipo. */
export const setSesion = (s: Sesion, recordar?: boolean) => {
  const fija = s.cajaId != null || (s.rol !== "SUPER_ADMIN" && (recordar ?? getRecordar()));
  del(S_KEY);
  try { sessionStorage.removeItem(S_KEY); } catch { /* */ }
  if (fija) set(S_KEY, s);
  else try { sessionStorage.setItem(S_KEY, JSON.stringify(s)); } catch { set(S_KEY, s); }
};

export const getRecordar = (): boolean => get<boolean>(RECORDAR_KEY) === true;
export const setRecordar = (v: boolean) => set(RECORDAR_KEY, v);

export const cerrarSesion = () => {
  del(S_KEY);
  del(PERMISO_KEY);
  try { sessionStorage.removeItem(S_KEY); } catch { /* */ }
};

export const getCajaToken = () => get<string>(CAJA_KEY) ?? "";
export const setCajaToken = (t: string) => set(CAJA_KEY, t);

export const getPermiso = () => get<string>(PERMISO_KEY) ?? "";
export const setPermiso = (p: string) => set(PERMISO_KEY, p);

export const getTasa = () => get<string>(TASA_KEY) ?? "40";
export const setTasa = (t: string) => set(TASA_KEY, t);

const TURNO_KEY = "kioskpos.turno";
export const getTurnoId = () => get<number>(TURNO_KEY);
export const setTurnoId = (id: number | null) => (id == null ? del(TURNO_KEY) : set(TURNO_KEY, id));
