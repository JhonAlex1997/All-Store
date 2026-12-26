import { NotaDebitoRequest } from '../../core/api/models/nota-debito-request';
import { centimos, soles } from '../caja/calculo';

export type MotivoDebito = NotaDebitoRequest['motivo'];
/** Catálogo 07 de SUNAT: 10 gravado, 20 exonerado, 30 inafecto. */
export type Afectacion = '10' | '20' | '30';

export interface Concepto {
  descripcion: string;
  monto: number | null;
  afectacion: Afectacion;
}

export const MOTIVOS_DEBITO: { valor: MotivoDebito; etiqueta: string; ayuda: string; ejemplo: string; afectacion: Afectacion }[] = [
  { valor: 'AUMENTO_VALOR', etiqueta: 'Aumento en el valor', ayuda: 'Se cobró de menos o el precio pactado subió.',
    ejemplo: 'Ej. Diferencia de precio', afectacion: '10' },
  { valor: 'PENALIDADES', etiqueta: 'Penalidad', ayuda: 'El cliente incumplió lo pactado. Siempre va sin IGV.',
    ejemplo: 'Ej. Penalidad por pago fuera de plazo', afectacion: '30' },
  { valor: 'INTERESES_MORA', etiqueta: 'Intereses por mora', ayuda: 'Pagó tarde. Suelen ir sin IGV: confírmalo con tu contador.',
    ejemplo: 'Ej. Intereses de noviembre', afectacion: '30' },
  { valor: 'OTROS_CONCEPTOS', etiqueta: 'Otros conceptos', ayuda: 'Un cobro adicional que no es ninguno de los anteriores.',
    ejemplo: 'Ej. Gasto de envío no cobrado', afectacion: '10' },
];

export const AFECTACIONES: { valor: Afectacion; etiqueta: string }[] = [
  { valor: '10', etiqueta: 'IGV incluido' },
  { valor: '30', etiqueta: 'Inafecto (sin IGV)' },
  { valor: '20', etiqueta: 'Exonerado (sin IGV)' },
];

const TASA_IGV = 0.18;

export function motivoDebito(valor: MotivoDebito) {
  return MOTIVOS_DEBITO.find((m) => m.valor === valor)!;
}

/** Nombre del motivo en el comprobante ya emitido. */
export function etiquetaMotivoDebito(valor?: MotivoDebito): string {
  return valor ? motivoDebito(valor).etiqueta : '';
}

/** Al cambiar el motivo, cada concepto toma la afectación habitual de ese motivo. */
export function conMotivo(conceptos: Concepto[], motivo: MotivoDebito): Concepto[] {
  return conceptos.map((c) => ({ ...c, afectacion: motivoDebito(motivo).afectacion }));
}

/** Total a cobrar y el IGV que incluye, redondeado por concepto como lo hace el servidor. */
export function totalesDebito(conceptos: Concepto[]): { total: number; igv: number } {
  let total = 0;
  let igv = 0;
  for (const c of conceptos) {
    const monto = centimos(c.monto ?? 0);
    total += monto;
    if (c.afectacion === '10') igv += monto - Math.round(monto / (1 + TASA_IGV));
  }
  return { total: soles(total), igv: soles(igv) };
}

/** Qué falta para emitir; null si está completa. */
export function problemaDebito(d: {
  serieId: number | null; sustento: string; conceptos: Concepto[]; efectivo: boolean; recibido: number | null;
}): string | null {
  if (!d.serieId) return 'No hay una serie de nota de débito activa para este comprobante. Créala en Empresa.';
  if (!d.sustento.trim()) return 'Explica el motivo (sustento): SUNAT lo exige.';
  if (!d.conceptos.length) return 'Agrega al menos un concepto.';
  if (d.conceptos.some((c) => !c.descripcion.trim())) return 'Describe qué se cobra en cada concepto.';
  if (d.conceptos.some((c) => !c.monto || c.monto <= 0)) return 'Cada concepto necesita un monto mayor a cero.';
  if (d.efectivo && d.recibido && centimos(d.recibido) < centimos(totalesDebito(d.conceptos).total)) return 'El efectivo recibido no alcanza.';
  return null;
}
