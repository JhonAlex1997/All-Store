import { HttpContext } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, input, model, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ButtonModule } from 'primeng/button';
import { DialogModule } from 'primeng/dialog';
import { InputNumberModule } from 'primeng/inputnumber';
import { InputTextModule } from 'primeng/inputtext';
import { SelectModule } from 'primeng/select';

import { SerieResponse } from '../../core/api/models/serie-response';
import { VentaResponse } from '../../core/api/models/venta-response';
import { SerieControllerService } from '../../core/api/services/serie-controller.service';
import { VentaControllerService } from '../../core/api/services/venta-controller.service';
import { mensajeDeError } from '../../core/http/error-api';
import { SIN_AVISO } from '../../core/http/errores.interceptor';
import { nuevaClave } from '../../core/http/idempotencia.interceptor';
import { SolesPipe } from '../../shared/formato/soles.pipe';
import { METODOS_PAGO, MetodoPago } from '../../shared/ventas/etiquetas-venta';
import { redondear, vuelto } from '../caja/calculo';
import {
  AFECTACIONES, Concepto, conMotivo, MotivoDebito, motivoDebito, MOTIVOS_DEBITO, problemaDebito, totalesDebito,
} from './nota-debito-reglas';

/** Nota de débito: cobra un monto adicional sobre una boleta o factura. No mueve prendas y entra a la caja abierta. */
@Component({
  selector: 'as-nota-debito-dialogo',
  imports: [FormsModule, ButtonModule, DialogModule, InputNumberModule, InputTextModule, SelectModule, SolesPipe],
  templateUrl: './nota-debito-dialogo.html',
  styleUrl: './nota-debito-dialogo.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotaDebitoDialogo {
  private readonly api = inject(VentaControllerService);
  private readonly seriesApi = inject(SerieControllerService);

  readonly venta = input.required<VentaResponse>();
  readonly visible = model(false);
  readonly emitida = output<VentaResponse>();

  protected readonly motivos = MOTIVOS_DEBITO;
  protected readonly afectaciones = AFECTACIONES;
  protected readonly metodos = METODOS_PAGO;

  protected readonly motivo = signal<MotivoDebito>('AUMENTO_VALOR');
  protected readonly sustento = signal('');
  protected readonly conceptos = signal<Concepto[]>([]);
  protected readonly metodo = signal<MetodoPago>('EFECTIVO');
  protected readonly recibido = signal<number | null>(null);
  protected readonly referencia = signal('');
  protected readonly series = signal<SerieResponse[]>([]);
  protected readonly serieId = signal<number | null>(null);
  protected readonly enviando = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly datosMotivo = computed(() => motivoDebito(this.motivo()));
  protected readonly esPenalidad = computed(() => this.motivo() === 'PENALIDADES');
  protected readonly totales = computed(() => totalesDebito(this.conceptos()));
  protected readonly vuelto = computed(() => {
    const r = this.recibido();
    return r ? vuelto(r, this.totales().total) : 0;
  });

  /** Una clave por nota: si se corta la red y se reintenta, el servidor no la emite dos veces. */
  private clave = nuevaClave();

  protected async alAbrir(): Promise<void> {
    this.clave = nuevaClave();
    this.motivo.set('AUMENTO_VALOR');
    this.sustento.set('');
    this.conceptos.set([this.nuevoConcepto()]);
    this.metodo.set('EFECTIVO');
    this.recibido.set(null);
    this.referencia.set('');
    this.error.set(null);
    this.series.set([]);
    this.serieId.set(null);
    try {
      const v = this.venta();
      // La serie empieza con la misma letra que el comprobante que modifica (B o F).
      const inicial = (v.numero ?? '').charAt(0);
      const series = await this.seriesApi.serieListar({ tipoComprobante: 'NOTA_DEBITO', establecimientoId: v.establecimientoId }, sinAviso());
      this.series.set(series.filter((s) => s.activo && s.codigo?.startsWith(inicial)));
      this.serieId.set(this.series()[0]?.id ?? null);
    } catch (e) {
      this.error.set(mensajeDeError(e));
    }
  }

  protected cambiarMotivo(motivo: MotivoDebito): void {
    this.motivo.set(motivo);
    this.conceptos.update((cs) => conMotivo(cs, motivo));
  }

  protected agregar(): void {
    this.conceptos.update((cs) => [...cs, this.nuevoConcepto()]);
  }

  protected quitar(i: number): void {
    this.conceptos.update((cs) => cs.filter((_, j) => j !== i));
  }

  protected actualizar(i: number, cambio: Partial<Concepto>): void {
    this.conceptos.update((cs) => cs.map((c, j) => (j === i ? { ...c, ...cambio } : c)));
  }

  protected async emitir(): Promise<void> {
    if (this.enviando()) return;
    const efectivo = this.metodo() === 'EFECTIVO';
    const problema = problemaDebito({
      serieId: this.serieId(), sustento: this.sustento(), conceptos: this.conceptos(), efectivo, recibido: this.recibido(),
    });
    this.error.set(problema);
    if (problema) return;
    this.enviando.set(true);
    try {
      const recibido = this.recibido();
      const nota = await this.api.ventaEmitirNotaDebito({
        id: this.venta().id!,
        'Idempotency-Key': this.clave,
        body: {
          serieId: this.serieId()!,
          motivo: this.motivo(),
          sustento: this.sustento().trim(),
          conceptos: this.conceptos().map((c) => ({
            descripcion: c.descripcion.trim(), monto: redondear(c.monto!), tipoAfectacionIgv: c.afectacion,
          })),
          pagos: [{
            metodo: this.metodo(),
            monto: this.totales().total,
            montoRecibido: efectivo && recibido ? redondear(recibido) : undefined,
            referencia: efectivo ? undefined : this.referencia().trim() || undefined,
          }],
        },
      }, sinAviso());
      this.visible.set(false);
      this.emitida.emit(nota);
    } catch (e) {
      this.error.set(mensajeDeError(e));
    } finally {
      this.enviando.set(false);
    }
  }

  private nuevoConcepto(): Concepto {
    return { descripcion: '', monto: null, afectacion: motivoDebito(this.motivo()).afectacion };
  }
}

/** Los errores se muestran dentro del diálogo, sin el aviso flotante. */
function sinAviso(): HttpContext {
  return new HttpContext().set(SIN_AVISO, true);
}
