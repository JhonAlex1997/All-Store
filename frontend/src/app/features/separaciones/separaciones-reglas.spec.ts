import { estadoDe, fecha, parametrosDe } from './separaciones-reglas';

describe('separaciones-reglas', () => {
  it('traduce cada filtro a los parámetros de la API', () => {
    expect(parametrosDe('EN_PLAZO')).toEqual({ vigencia: 'EN_PLAZO' });
    expect(parametrosDe('VENCIDAS')).toEqual({ vigencia: 'VENCIDA' });
    expect(parametrosDe('ENTREGADAS')).toEqual({ estado: 'ENTREGADA' });
    expect(parametrosDe('ANULADAS')).toEqual({ estado: 'ANULADA' });
    expect(parametrosDe('TODAS')).toEqual({});
  });

  it('muestra los días que quedan para recoger', () => {
    const s = estadoDe({ estado: 'PENDIENTE', vencida: false, diasRestantes: 4, vence: '2026-12-27' });
    expect(s.etiqueta).toBe('Por recoger');
    expect(s.detalle).toBe('hasta el 27/12/2026 (4 días)');
    expect(estadoDe({ estado: 'PENDIENTE', vencida: false, diasRestantes: 0, vence: '2026-12-23' }).etiqueta).toBe('Recoge hoy');
  });

  it('distingue vencida, entregada y anulada', () => {
    expect(estadoDe({ estado: 'PENDIENTE', vencida: true, vence: '2026-12-10' }).detalle).toBe('debía recoger hasta el 10/12/2026');
    expect(estadoDe({ estado: 'ENTREGADA', comprobante: 'B001-00000020' }).detalle).toBe('con B001-00000020');
    expect(estadoDe({ estado: 'ANULADA', motivoAnulacion: 'No recogió' }).detalle).toBe('No recogió');
    expect(fecha(undefined)).toBe('');
  });
});
