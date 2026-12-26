import { Concepto, conMotivo, etiquetaMotivoDebito, problemaDebito, totalesDebito } from './nota-debito-reglas';

const concepto = (cambio: Partial<Concepto> = {}): Concepto => ({ descripcion: 'Ajuste', monto: 23.6, afectacion: '10', ...cambio });
const completa = { serieId: 1, sustento: 'Diferencia de precio', conceptos: [concepto()], efectivo: true, recibido: null };

describe('nota-debito-reglas', () => {
  it('separa el IGV incluido solo en lo gravado', () => {
    expect(totalesDebito([concepto()])).toEqual({ total: 23.6, igv: 3.6 });
    expect(totalesDebito([concepto(), concepto({ monto: 50, afectacion: '30' })])).toEqual({ total: 73.6, igv: 3.6 });
    expect(totalesDebito([concepto({ monto: null })])).toEqual({ total: 0, igv: 0 });
  });

  it('la penalidad deja todos los conceptos sin IGV', () => {
    const r = conMotivo([concepto(), concepto({ afectacion: '20' })], 'PENALIDADES');
    expect(r.map((c) => c.afectacion)).toEqual(['30', '30']);
    expect(conMotivo(r, 'AUMENTO_VALOR')[0].afectacion).toBe('10');
  });

  it('dice qué falta antes de emitir', () => {
    expect(problemaDebito(completa)).toBeNull();
    expect(problemaDebito({ ...completa, serieId: null })).toContain('serie');
    expect(problemaDebito({ ...completa, sustento: '  ' })).toContain('sustento');
    expect(problemaDebito({ ...completa, conceptos: [] })).toContain('al menos un concepto');
    expect(problemaDebito({ ...completa, conceptos: [concepto({ descripcion: '' })] })).toContain('Describe');
    expect(problemaDebito({ ...completa, conceptos: [concepto({ monto: 0 })] })).toContain('mayor a cero');
  });

  it('avisa si el efectivo no alcanza, solo cuando se paga en efectivo', () => {
    expect(problemaDebito({ ...completa, recibido: 20 })).toBe('El efectivo recibido no alcanza.');
    expect(problemaDebito({ ...completa, recibido: 50 })).toBeNull();
    expect(problemaDebito({ ...completa, efectivo: false, recibido: 20 })).toBeNull();
  });

  it('nombra el motivo de una nota emitida', () => {
    expect(etiquetaMotivoDebito('PENALIDADES')).toBe('Penalidad');
    expect(etiquetaMotivoDebito(undefined)).toBe('');
  });
});
