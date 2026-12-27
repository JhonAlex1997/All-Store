import { abreviaturaColor } from './abreviatura-color';

describe('abreviaturaColor', () => {
  it('toma tres letras, o las iniciales si son varias palabras', () => {
    expect(abreviaturaColor('Verde', [])).toBe('VER');
    expect(abreviaturaColor('Azul oscuro', [])).toBe('AZO');
    expect(abreviaturaColor('  Café con leche ', [])).toBe('CAL');
  });

  it('quita tildes y eñes, que el SKU no admite', () => {
    expect(abreviaturaColor('Ñandú', [])).toBe('NAN');
    expect(abreviaturaColor('   ', [])).toBe('');
  });

  it('no repite una abreviatura que ya usa otro color', () => {
    expect(abreviaturaColor('Verano', ['ver', 'VER2'])).toBe('VER3');
  });
});
