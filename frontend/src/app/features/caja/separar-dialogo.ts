import { HttpContext } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, model, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ButtonModule } from 'primeng/button';
import { DialogModule } from 'primeng/dialog';
import { InputNumberModule } from 'primeng/inputnumber';
import { InputTextModule } from 'primeng/inputtext';

import { SeparacionResponse } from '../../core/api/models/separacion-response';
import { SeparacionControllerService } from '../../core/api/services/separacion-controller.service';
import { mensajeDeError } from '../../core/http/error-api';
import { SIN_AVISO } from '../../core/http/errores.interceptor';
import { nuevaClave } from '../../core/http/idempotencia.interceptor';
import { SolesPipe } from '../../shared/formato/soles.pipe';
import { centimos, redondear, soles, vuelto } from './calculo';
import { CajaStore } from './caja.store';
import { METODOS_PAGO, MetodoPago } from './etiquetas';

const DIAS_PLAZO = 7;

/**
 * Separar el carrito con un adelanto: las prendas se apartan 7 días para el cliente (identificado) y el
 * adelanto entra a esta caja con un recibo interno. Al recoger se cobra el saldo.
 */
@Component({
  selector: 'as-separar-dialogo',
  imports: [FormsModule, ButtonModule, DialogModule, InputNumberModule, InputTextModule, SolesPipe],
  template: `
    <p-dialog [visible]="visible()" (visibleChange)="visible.set($event)" (onShow)="alAbrir()" [modal]="true"
              [draggable]="false" header="Separar con adelanto" [style]="{ width: 'min(560px, 96vw)' }"
              [closeOnEscape]="!enviando()">
      @if (!store.cliente()) {
        <p class="aviso">Identifica al cliente con su DNI o RUC (en «Comprobante de esta venta»): es quien vuelve a recoger.</p>
      } @else {
        <div class="resumen">
          <div><span>Cliente</span><b>{{ store.cliente()?.nombre }}</b></div>
          <div><span>Total</span><b>{{ total() | soles }}</b></div>
          <div><span>Recoger hasta</span><b>{{ vence }}</b></div>
        </div>

        <div class="metodos" role="group" aria-label="Medio de pago del adelanto">
          @for (m of metodos; track m.valor) {
            <button type="button" class="metodo" [class.activo]="metodo() === m.valor" (click)="metodo.set(m.valor)">
              <i [class]="m.icono"></i>{{ m.etiqueta }}
            </button>
          }
        </div>

        <div class="campos">
          <label for="adelanto">Adelanto</label>
          <p-inputnumber inputId="adelanto" [ngModel]="monto()" (ngModelChange)="monto.set($event)" mode="currency"
                         currency="PEN" locale="es-PE" [min]="0" [max]="total()" placeholder="S/ 0.00" fluid />
          @if (metodo() === 'EFECTIVO') {
            <label for="recibido">¿Con cuánto paga? (opcional)</label>
            <p-inputnumber inputId="recibido" [ngModel]="recibido()" (ngModelChange)="recibido.set($event)" mode="currency"
                           currency="PEN" locale="es-PE" [min]="0" fluid />
          } @else {
            <label for="referencia">N° de operación (opcional)</label>
            <input pInputText id="referencia" [(ngModel)]="referencia" maxlength="50" />
          }
        </div>

        <div class="cifras">
          <div><span>Saldo al recoger</span><strong>{{ saldo() | soles }}</strong></div>
          @if (metodo() === 'EFECTIVO' && cambio() > 0) {
            <div class="vuelto"><span>Vuelto</span><strong>{{ cambio() | soles }}</strong></div>
          }
        </div>
        <small class="ayuda">Las prendas se apartan: no se podrán vender a otro cliente mientras esté separada.
          No es un comprobante; al recoger se emite la boleta o factura por el total.</small>
        @if (problema(); as p) { <small class="error">{{ p }}</small> }
        @if (error(); as e) { <small class="error">{{ e }}</small> }
      }
      <ng-template #footer>
        <p-button label="Volver" [text]="true" severity="secondary" (onClick)="visible.set(false)" />
        <p-button label="Separar" icon="pi pi-bookmark" [loading]="enviando()" [disabled]="!store.cliente() || !!problema()"
                  (onClick)="confirmar()" />
      </ng-template>
    </p-dialog>
  `,
  styles: `
    .aviso { color: #7a4d00; background: #fff7e6; border: 1px solid #f3d9a4; padding: .75rem; border-radius: 8px; }
    .resumen { display: grid; grid-template-columns: repeat(3, 1fr); gap: .75rem; margin-bottom: 1rem;
      div { display: flex; flex-direction: column; } span { font-size: 12px; color: var(--as-texto-suave); } }
    .metodos { display: grid; grid-template-columns: repeat(3, 1fr); gap: .4rem; margin-bottom: 1rem; }
    .metodo { display: flex; gap: .4rem; align-items: center; justify-content: center; padding: .5rem; border-radius: 8px;
      border: 1px solid #ddd; background: #fff; cursor: pointer; font-size: 13px;
      &.activo { background: #1f1f1f; color: #fff; border-color: #1f1f1f; } }
    .campos { display: flex; flex-direction: column; gap: .35rem; label { font-size: 13px; font-weight: 600; margin-top: .3rem; } }
    .cifras { display: flex; gap: 2rem; margin: 1rem 0 .5rem; div { display: flex; flex-direction: column; }
      span { font-size: 12px; color: var(--as-texto-suave); } strong { font-size: 1.3rem; } .vuelto strong { color: #157347; } }
    .ayuda { display: block; color: var(--as-texto-suave); font-size: 12px; }
    .error { display: block; color: var(--p-red-600, #c62828); margin-top: .4rem; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SepararDialogo {
  protected readonly store = inject(CajaStore);
  private readonly api = inject(SeparacionControllerService);

  readonly visible = model(false);
  readonly separada = output<SeparacionResponse>();

  protected readonly metodos = METODOS_PAGO;
  protected readonly metodo = signal<MetodoPago>('EFECTIVO');
  /** Vacío al abrir: lo que se escribe no se suma a un 0.00. */
  protected readonly monto = signal<number | null>(null);
  protected readonly recibido = signal<number | null>(null);
  protected referencia = '';
  protected readonly enviando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected vence = '';
  private clave = nuevaClave();

  protected readonly total = computed(() => this.store.totales().total);
  protected readonly saldo = computed(() => soles(centimos(this.total()) - centimos(this.monto() || 0)));
  protected readonly cambio = computed(() => {
    const r = this.recibido();
    return r ? vuelto(r, this.monto() || 0) : 0;
  });
  protected readonly problema = computed<string | null>(() => {
    const monto = this.monto() || 0;
    if (monto <= 0) return 'Escribe el adelanto.';
    if (centimos(monto) > centimos(this.total())) return 'El adelanto no puede superar el total.';
    const r = this.recibido();
    if (this.metodo() === 'EFECTIVO' && r != null && r > 0 && centimos(r) < centimos(monto)) {
      return 'El efectivo recibido no alcanza para el adelanto.';
    }
    return null;
  });

  protected alAbrir(): void {
    this.clave = nuevaClave();
    this.metodo.set('EFECTIVO');
    this.monto.set(null);
    this.recibido.set(null);
    this.referencia = '';
    this.error.set(null);
    const fecha = new Date(Date.now() + DIAS_PLAZO * 86_400_000);
    this.vence = new Intl.DateTimeFormat('es-PE', { day: '2-digit', month: '2-digit', year: 'numeric', timeZone: 'America/Lima' })
      .format(fecha);
    setTimeout(() => document.querySelector<HTMLInputElement>('#adelanto')?.focus(), 150);
  }

  protected async confirmar(): Promise<void> {
    const cliente = this.store.cliente();
    if (!cliente?.id || this.problema() || this.enviando()) return;
    const efectivo = this.metodo() === 'EFECTIVO';
    this.enviando.set(true);
    this.error.set(null);
    try {
      const s = await this.api.separacionCrear({
        'Idempotency-Key': this.clave,
        body: {
          clienteId: cliente.id,
          vendedorId: this.store.vendedorId() ?? undefined,
          items: this.store.lineas().map((l) => ({ varianteId: l.varianteId, cantidad: l.cantidad, regalo: l.regalo || undefined })),
          porMayor: this.store.porMayorManual() || undefined,
          adelanto: {
            metodo: this.metodo(),
            monto: redondear(this.monto() ?? 0),
            montoRecibido: efectivo && this.recibido() ? redondear(this.recibido()) : undefined,
            referencia: !efectivo ? this.referencia.trim() || undefined : undefined,
          },
        },
      }, new HttpContext().set(SIN_AVISO, true));
      this.visible.set(false);
      this.separada.emit(s);
    } catch (e) {
      this.error.set(mensajeDeError(e));
    } finally {
      this.enviando.set(false);
    }
  }
}
