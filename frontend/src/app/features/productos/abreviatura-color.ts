/** Propone la abreviatura de un color para el SKU: «Verde» → VER, «Azul oscuro» → AZO; si ya se usa, le agrega un número. */
export function abreviaturaColor(nombre: string, usadas: string[]): string {
  const palabras = nombre
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toUpperCase()
    .split(/[^A-Z0-9]+/)
    .filter(Boolean);
  if (!palabras.length) return '';
  const base = palabras.length === 1 ? palabras[0].slice(0, 3) : palabras[0].slice(0, 2) + palabras[palabras.length - 1][0];
  const ocupadas = new Set(usadas.map((u) => u.toUpperCase()));
  let propuesta = base;
  for (let n = 2; ocupadas.has(propuesta); n++) propuesta = base + n;
  return propuesta;
}
