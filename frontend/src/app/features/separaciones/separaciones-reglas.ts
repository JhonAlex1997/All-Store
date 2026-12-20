import { SeparacionResponse } from '../../core/api/models/separacion-response';

export type Filtro = 'EN_PLAZO' | 'VENCIDAS' | 'ENTREGADAS' | 'ANULADAS' | 'TODAS';

export const FILTROS: { valor: Filtro; etiqueta: string }[] = [
  { valor: 'EN_PLAZO', etiqueta: 'Por recoger' },
  { valor: 'VENCIDAS', etiqueta: 'Vencidas' },
  { valor: 'ENTREGADAS', etiqueta: 'Entregadas' },
  { valor: 'ANULADAS', etiqueta: 'Anuladas' },
  { valor: 'TODAS', etiqueta: 'Todas' },
];

/** Filtro de la pantalla → parámetros de GET /api/separaciones. */
export function parametrosDe(filtro: Filtro): { estado?: 'PENDIENTE' | 'ENTREGADA' | 'ANULADA'; vigencia?: string } {
  switch (filtro) {
    case 'EN_PLAZO': return { vigencia: 'EN_PLAZO' };
    case 'VENCIDAS': return { vigencia: 'VENCIDA' };
    case 'ENTREGADAS': return { estado: 'ENTREGADA' };
    case 'ANULADAS': return { estado: 'ANULADA' };
    default: return {};
  }
}

export interface EstadoVisible {
  etiqueta: string;
  severidad: 'success' | 'info' | 'warn' | 'danger' | 'secondary' | 'contrast';
  detalle: string;
}

/** El plazo vencido no es un estado guardado: sale de la fecha. */
export function estadoDe(s: SeparacionResponse): EstadoVisible {
  const hasta = fecha(s.vence);
  if (s.estado === 'ENTREGADA') return { etiqueta: 'Entregada', severidad: 'success', detalle: `con ${s.comprobante ?? '-'}` };
  if (s.estado === 'ANULADA') return { etiqueta: 'Anulada', severidad: 'secondary', detalle: s.motivoAnulacion ?? '' };
  if (s.vencida) return { etiqueta: 'Plazo vencido', severidad: 'danger', detalle: `debía recoger hasta el ${hasta}` };
  const dias = s.diasRestantes ?? 0;
  return {
    etiqueta: dias === 0 ? 'Recoge hoy' : 'Por recoger',
    severidad: dias <= 1 ? 'warn' : 'info',
    detalle: dias === 0 ? `último día: hoy ${hasta}` : `hasta el ${hasta} (${dias} día${dias === 1 ? '' : 's'})`,
  };
}

/** "2026-11-28" → "28/11/2026". */
export function fecha(iso?: string): string {
  return iso ? iso.split('-').reverse().join('/') : '';
}
