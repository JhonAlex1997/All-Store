import { HttpContext } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, effect, inject, input, signal, untracked } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ButtonModule } from 'primeng/button';
import { TagModule } from 'primeng/tag';

import { ComparacionSireResponse } from '../../core/api/models/comparacion-sire-response';
import { DiferenciaSire } from '../../core/api/models/diferencia-sire';
import { SireControllerService } from '../../core/api/services/sire-controller.service';
import { mensajeDeError } from '../../core/http/error-api';
import { SIN_AVISO } from '../../core/http/errores.interceptor';
import { SolesPipe } from '../../shared/formato/soles.pipe';

const CADA_MS = 5_000;
/** SUNAT suele tardar segundos; pasados 5 minutos es mejor volver a intentarlo más tarde. */
const INTENTOS = 60;

const TIPOS: Record<NonNullable<DiferenciaSire['tipo']>, { etiqueta: string; severidad: 'warn' | 'danger' | 'info' }> = {
  SOLO_EN_SUNAT: { etiqueta: 'Solo en SUNAT', severidad: 'warn' },
  SOLO_EN_SISTEMA: { etiqueta: 'Solo en el sistema', severidad: 'danger' },
  IMPORTE_DISTINTO: { etiqueta: 'Importe distinto', severidad: 'info' },
};

/** Trae del SIRE la propuesta del mes y muestra en qué se diferencia del registro del sistema. */
@Component({
  selector: 'as-comparacion-sire',
  imports: [RouterLink, ButtonModule, TagModule, SolesPipe],
  template: `
    <section class="as-tarjeta">
      <div class="cabeza">
        <div><b>Propuesta de SUNAT</b><small class="as-sutil">Compárala con tu registro antes de aceptarla o reemplazarla en el portal del SIRE.</small></div>
        <span class="as-espacio"></span>
        <p-button [label]="resultado() ? 'Volver a comparar' : 'Comparar con SUNAT'" icon="pi pi-sync" severity="secondary" [outlined]="true"
                  [loading]="ocupado()" (onClick)="comparar()" />
      </div>
      @if (ocupado()) { <p class="as-sutil" role="status">SUNAT está preparando la propuesta{{ avance() ? ' (' + avance() + ')' : '' }}…</p> }
      @if (error()) { <p class="as-error" role="alert">{{ error() }}</p> }
      @if (resultado(); as r) {
        <p role="status" [class.ok]="!r.diferencias?.length">
          @if (r.diferencias?.length) { <b>{{ r.diferencias!.length }} diferencia{{ r.diferencias!.length === 1 ? '' : 's' }}.</b> }
          @else { <i class="pi pi-check-circle" aria-hidden="true"></i> <b>Todo coincide.</b> }
          {{ r.coinciden }} de {{ r.enRegistro }} comprobantes del sistema coinciden. SUNAT suma {{ r.totalPropuesta | soles }} y el sistema {{ r.totalRegistro | soles }}.
        </p>
        @if (r.diferencias?.length) {
          <div class="tabla"><table>
            <thead><tr><th>Diferencia</th><th>Comprobante</th><th>{{ libro() === 'VENTAS' ? 'Cliente' : 'Proveedor' }}</th><th class="num">Total SUNAT</th><th class="num">Total sistema</th></tr></thead>
            <tbody>
              @for (d of r.diferencias!.slice(0, tope()); track $index) {
                <tr>
                  <td>@if (d.tipo) { <p-tag [value]="tipos[d.tipo].etiqueta" [severity]="tipos[d.tipo].severidad" /> }</td>
                  <td>@if (d.documentoId) { <a [routerLink]="[libro() === 'VENTAS' ? '/ventas' : '/compras', d.documentoId]" class="as-codigo">{{ d.serie }}-{{ d.numero }}</a> }
                    @else { <span class="as-codigo">{{ d.serie }}-{{ d.numero }}</span> }<br /><small class="as-sutil">{{ d.fecha }}</small></td>
                  <td>{{ d.contraparte }}<br /><small class="as-sutil">{{ d.contraparteDocumento }}</small></td>
                  <td class="num">{{ d.totalSunat == null ? '—' : (d.totalSunat | soles) }}</td>
                  <td class="num">{{ d.totalSistema == null ? '—' : (d.totalSistema | soles) }}</td>
                </tr>
              }
            </tbody>
          </table></div>
          @if (r.diferencias!.length > tope()) { <p-button label="Ver todas" size="small" [text]="true" (onClick)="tope.set(r.diferencias!.length)" /> }
        }
      }
    </section>
  `,
  styles: `
    :host { display: block; margin-bottom: 1rem; font-size: 13px; }
    .cabeza { display: flex; align-items: center; gap: .6rem; flex-wrap: wrap; div { display: flex; flex-direction: column; gap: .1rem; flex: 1 1 14rem; } small { font-size: 12.5px; } }
    p { margin: .7rem 0 0; } .ok i { color: #2e7d4f; }
    .tabla { overflow-x: auto; margin-top: .6rem; }
    table { width: 100%; border-collapse: collapse; th { text-align: left; font-size: 12px; font-weight: 600; color: var(--as-texto-suave); padding: .35rem .4rem; border-bottom: 1px solid var(--as-borde); }
      td { padding: .4rem; border-bottom: 1px dashed var(--as-borde); } }
    .num { text-align: right; white-space: nowrap; font-variant-numeric: tabular-nums; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ComparacionSire {
  private readonly api = inject(SireControllerService);

  readonly libro = input.required<'VENTAS' | 'COMPRAS'>();
  readonly periodo = input.required<string>();

  protected readonly tipos = TIPOS;
  protected readonly resultado = signal<ComparacionSireResponse | null>(null);
  protected readonly avance = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly tope = signal(50);
  /** Cambia con cada consulta, con el periodo y al salir: lo que llegue de una anterior se descarta. */
  private turno = 0;

  constructor() {
    effect(() => {
      this.libro();
      this.periodo();
      untracked(() => this.reiniciar());
    });
    inject(DestroyRef).onDestroy(() => this.turno++);
  }

  protected async comparar(): Promise<void> {
    this.reiniciar();
    const turno = this.turno;
    const libro = this.libro();
    const periodo = this.periodo();
    const ctx = new HttpContext().set(SIN_AVISO, true);
    this.ocupado.set(true);
    try {
      let r = await this.api.sirePedir({ libro, periodo }, ctx);
      for (let i = 0; !r.lista && i < INTENTOS; i++) {
        await new Promise((listo) => setTimeout(listo, i === 0 ? 2_000 : CADA_MS));
        if (turno !== this.turno) return;
        r = await this.api.sireComparar({ libro, periodo, ticket: r.ticket! }, ctx);
        if (turno !== this.turno) return;
        this.avance.set(r.estadoSunat ?? null);
      }
      if (r.lista) this.resultado.set(r);
      else this.error.set('SUNAT sigue preparando la propuesta. Inténtalo de nuevo en unos minutos.');
    } catch (e) {
      if (turno === this.turno) this.error.set(mensajeDeError(e));
    } finally {
      if (turno === this.turno) this.ocupado.set(false);
    }
  }

  private reiniciar(): void {
    this.turno++;
    this.resultado.set(null);
    this.avance.set(null);
    this.error.set(null);
    this.ocupado.set(false);
    this.tope.set(50);
  }
}
