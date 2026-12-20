import { HttpContext } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { DialogModule } from 'primeng/dialog';
import { InputNumberModule } from 'primeng/inputnumber';
import { InputTextModule } from 'primeng/inputtext';
import { SelectModule } from 'primeng/select';
import { SelectButtonModule } from 'primeng/selectbutton';
import { TableLazyLoadEvent, TableModule } from 'primeng/table';
import { TagModule } from 'primeng/tag';
import { TooltipModule } from 'primeng/tooltip';

import { SeparacionResponse } from '../../core/api/models/separacion-response';
import { SeparacionControllerService } from '../../core/api/services/separacion-controller.service';
import { mensajeDeError } from '../../core/http/error-api';
import { SIN_AVISO } from '../../core/http/errores.interceptor';
import { nuevaClave } from '../../core/http/idempotencia.interceptor';
import { esEdicionConcurrente, ifMatch } from '../../core/http/version';
import { FechaLimaPipe } from '../../shared/formato/fecha-lima.pipe';
import { SolesPipe } from '../../shared/formato/soles.pipe';
import { abrirPdf, imprimirPdf } from '../../shared/impresion/imprimir-pdf';
import { etiquetaMetodo, METODOS_PAGO, MetodoPago } from '../../shared/ventas/etiquetas-venta';
import { estadoDe, FILTROS, Filtro, parametrosDe } from './separaciones-reglas';

const POR_PAGINA = 25;

/**
 * Separaciones con adelanto: se hacen en el punto de venta con «Separar con adelanto». Aquí se buscan, se
 * abonan, se extienden, se anulan o se entregan en la caja (se cobra el saldo).
 */
@Component({
  selector: 'as-separaciones-lista',
  imports: [FormsModule, RouterLink, ButtonModule, DialogModule, InputNumberModule, InputTextModule, SelectModule,
    SelectButtonModule, TableModule, TagModule, TooltipModule, FechaLimaPipe, SolesPipe],
  template: `
    <div class="as-pagina-titulo">
      <div>
        <h1>Separaciones</h1>
        <div class="as-sub">Prendas apartadas con adelanto para recoger hasta 7 días después (se puede extender). Mientras
          están separadas no se venden a otro cliente; al recoger se cobra el saldo y se emite el comprobante por el total.</div>
      </div>
      <span style="flex:1"></span>
      <p-button label="Nueva separación" icon="pi pi-plus" routerLink="/caja" />
    </div>

    <div class="as-tarjeta as-barra filtros">
      <p-selectbutton [options]="filtros" [(ngModel)]="filtro" (ngModelChange)="filtrar()" optionLabel="etiqueta"
                      optionValue="valor" [allowEmpty]="false" />
      <input pInputText type="search" [(ngModel)]="busqueda" (keydown.enter)="filtrar()" (search)="filtrar()"
             placeholder="Número, cliente o DNI/RUC" aria-label="Buscar separación" />
    </div>

    <div class="as-tarjeta">
      <p-table [value]="filas()" [lazy]="true" (onLazyLoad)="cargar($event)" [paginator]="true" [rows]="porPagina"
               [totalRecords]="total()" [loading]="cargando()" [first]="primero()" dataKey="id" styleClass="p-datatable-sm">
        <ng-template #header>
          <tr>
            <th style="width: 150px">Número</th><th style="width: 140px">Fecha</th><th>Cliente</th>
            <th class="num" style="width: 100px">Total</th><th class="num" style="width: 100px">Adelanto</th>
            <th class="num" style="width: 100px">Saldo</th><th style="width: 200px">Estado</th>
          </tr>
        </ng-template>
        <ng-template #body let-s>
          <tr class="fila" (click)="abrir(s)" (keydown.enter)="abrir(s)" tabindex="0">
            <td><b class="as-codigo">{{ s.numero }}</b></td>
            <td>{{ s.fechaEmision | fechaLima: 'fecha-hora' }}<br /><small class="as-sutil">{{ s.creadoPor }}</small></td>
            <td>{{ s.cliente?.nombre }}<br /><small class="as-sutil">{{ s.cliente?.numeroDocumento }}{{ s.cliente?.telefono ? ' · ' + s.cliente.telefono : '' }}</small></td>
            <td class="num">{{ s.total | soles }}</td>
            <td class="num">{{ s.adelanto | soles }}</td>
            <td class="num"><b>{{ s.saldo | soles }}</b></td>
            <td><p-tag [value]="estado(s).etiqueta" [severity]="estado(s).severidad" /><br />
              <small class="as-sutil">{{ estado(s).detalle }}</small></td>
          </tr>
        </ng-template>
        <ng-template #emptymessage>
          <tr><td colspan="7" class="as-vacio">No hay separaciones con esos filtros. Se hacen desde el punto de venta.</td></tr>
        </ng-template>
      </p-table>
    </div>

    <p-dialog [visible]="!!detalle()" (visibleChange)="cerrarDetalle()" [modal]="true" [draggable]="false"
              [header]="'Separación ' + (detalle()?.numero ?? '')" [style]="{ width: 'min(780px, 96vw)' }">
      @if (detalle(); as s) {
        <div class="cabecera">
          <div><span>Cliente</span><b>{{ s.cliente?.nombre }}</b>
            <small>{{ s.cliente?.tipoDocumento }} {{ s.cliente?.numeroDocumento }}{{ s.cliente?.telefono ? ' · ' + s.cliente?.telefono : '' }}</small></div>
          <div><span>Separada</span><b>{{ s.fechaEmision | fechaLima: 'fecha-hora' }}</b>
            <small>{{ s.establecimiento }} · {{ s.creadoPor }}{{ s.vendedor ? ' · vend. ' + s.vendedor : '' }}</small></div>
          <div><span>Estado</span><p-tag [value]="estado(s).etiqueta" [severity]="estado(s).severidad" /><small>{{ estado(s).detalle }}</small></div>
        </div>
        <table class="lineas">
          <thead><tr><th>Prenda</th><th class="num">Cant.</th><th class="num">P. unit.</th><th class="num">Importe</th></tr></thead>
          <tbody>
            @for (l of s.lineas; track l.item) {
              <tr><td>{{ l.modelo }} <span class="as-sutil">· {{ l.talla }} · {{ l.color }}</span>
                @if (l.campana) { <br /><small class="campana"><i class="pi pi-tag"></i> {{ l.campana }}</small> }</td>
                <td class="num">{{ l.cantidad }}</td><td class="num">{{ l.precioUnitario | soles }}</td><td class="num">{{ l.total | soles }}</td></tr>
            }
          </tbody>
          <tfoot>
            <tr><td colspan="3">Total</td><td class="num">{{ s.total | soles }}</td></tr>
            <tr><td colspan="3">Adelanto</td><td class="num">− {{ s.adelanto | soles }}</td></tr>
            <tr class="total"><td colspan="3">{{ s.estado === 'ENTREGADA' ? 'Saldo cobrado al recoger' : 'Saldo por pagar' }}</td><td class="num">{{ s.saldo | soles }}</td></tr>
          </tfoot>
        </table>
        <h3>Pagos del adelanto</h3>
        <table class="lineas">
          <tbody>
            @for (p of s.pagos; track p.id) {
              <tr><td>{{ p.fecha | fechaLima: 'fecha-hora' }} <span class="as-sutil">· {{ p.usuario }}</span></td>
                <td>{{ p.tipo === 'DEVOLUCION' ? 'Devolución · ' : '' }}{{ metodo(p.metodo ?? '') }}{{ p.referencia ? ' (op. ' + p.referencia + ')' : '' }}</td>
                <td class="num" [class.negativo]="p.tipo === 'DEVOLUCION'">{{ p.tipo === 'DEVOLUCION' ? '− ' : '' }}{{ p.monto | soles }}</td></tr>
            }
          </tbody>
        </table>
        @if (s.observacion) { <p class="as-sutil">Obs.: {{ s.observacion }}</p> }

        @if (accion() === 'abonar') {
          <div class="accion">
            <b>Nuevo abono</b>
            <div class="fila-accion">
              <p-select [options]="metodos" [(ngModel)]="metodoAccion" optionLabel="etiqueta" optionValue="valor" />
              <p-inputnumber [(ngModel)]="montoAccion" mode="currency" currency="PEN" locale="es-PE" [min]="0"
                             [max]="s.saldo ?? 0" placeholder="Monto" />
              @if (metodoAccion === 'EFECTIVO') {
                <p-inputnumber [(ngModel)]="recibidoAccion" mode="currency" currency="PEN" locale="es-PE" [min]="0"
                               placeholder="¿Con cuánto paga?" />
              } @else {
                <input pInputText [(ngModel)]="referenciaAccion" maxlength="50" placeholder="N° de operación" />
              }
            </div>
            <small class="as-sutil">Entra a tu caja abierta.</small>
          </div>
        } @else if (accion() === 'anular') {
          <div class="accion">
            <b>Anular la separación</b>
            <input pInputText [(ngModel)]="motivoAccion" maxlength="250" placeholder="Motivo (obligatorio)" />
            @if ((s.adelanto ?? 0) > 0) {
              <p-select [options]="opcionesDevolucion" [(ngModel)]="devolucionAccion" optionLabel="etiqueta" optionValue="valor" />
              <small class="as-sutil">Las prendas vuelven al stock. Si devuelves el adelanto ({{ s.adelanto | soles }}),
                sale de tu caja abierta.</small>
            }
          </div>
        }
        @if (error(); as e) { <small class="error">{{ e }}</small> }
      }
      <ng-template #footer>
        @if (detalle(); as s) {
          <div class="pie">
          <p-button label="Recibo" icon="pi pi-print" severity="secondary" [text]="true" (onClick)="recibo(s, 'TICKET')" />
          <p-button label="A4" icon="pi pi-file-pdf" severity="secondary" [text]="true" (onClick)="recibo(s, 'A4')" />
          <span style="flex:1"></span>
          @if (s.estado === 'PENDIENTE') {
            @if (accion()) {
              <p-button label="Cancelar" [text]="true" severity="secondary" (onClick)="accion.set(null)" />
              <p-button [label]="accion() === 'abonar' ? 'Registrar abono' : 'Anular separación'"
                        [severity]="accion() === 'anular' ? 'danger' : 'primary'" [loading]="ocupado()" (onClick)="confirmarAccion(s)" />
            } @else {
              <p-button label="Anular" severity="danger" [text]="true" (onClick)="iniciar('anular')" />
              <p-button label="+7 días" pTooltip="Extender el plazo para recoger 7 días más" tooltipPosition="top" icon="pi pi-calendar-plus" severity="secondary" [outlined]="true"
                        [loading]="ocupado()" (onClick)="extender(s)" />
              @if ((s.saldo ?? 0) > 0) {
                <p-button label="Abonar" icon="pi pi-plus" severity="secondary" [outlined]="true" (onClick)="iniciar('abonar')" />
              }
              <p-button label="Entregar en caja" icon="pi pi-wallet" (onClick)="entregar(s)" />
            }
          } @else if (s.comprobanteId) {
            <p-button [label]="'Ver ' + s.comprobante" icon="pi pi-receipt" severity="secondary" [outlined]="true"
                      [routerLink]="['/ventas', s.comprobanteId]" />
          }
          </div>
        }
      </ng-template>
    </p-dialog>
  `,
  styles: `
    .filtros { margin-bottom: 1rem; flex-wrap: wrap; gap: .6rem; input { min-width: 16rem; } }
    .fila { cursor: pointer; &:hover td { background: #faf8f8; } &:focus-visible { outline: 2px solid var(--as-rosa-fuerte); outline-offset: -2px; } }
    .num { text-align: right; font-variant-numeric: tabular-nums; }
    .cabecera { display: grid; grid-template-columns: repeat(auto-fit, minmax(190px, 1fr)); gap: 1rem; margin-bottom: 1rem;
      div { display: flex; flex-direction: column; gap: .15rem; align-items: flex-start; }
      span { color: var(--as-texto-suave); font-size: 12px; } small { color: var(--as-texto-suave); } }
    h3 { font-size: 14px; margin: .5rem 0; }
    .lineas { width: 100%; border-collapse: collapse; margin-bottom: 1rem; font-size: 13.5px;
      th, td { padding: .4rem .5rem; border-bottom: 1px solid #eee; text-align: left; }
      th { color: var(--as-texto-suave); font-weight: 600; font-size: 12px; } .num { text-align: right; }
      .total td { font-weight: 700; font-size: 15px; } .negativo { color: #b42318; } }
    .campana { color: #157347; }
    .accion { display: flex; flex-direction: column; gap: .5rem; padding: .75rem; border-radius: 8px; background: #faf8f8; }
    .fila-accion { display: flex; gap: .5rem; flex-wrap: wrap; }
    .pie { display: flex; flex-wrap: wrap; gap: .5rem; align-items: center; width: 100%;
      ::ng-deep .p-button { white-space: nowrap; } }
    .error { display: block; color: var(--p-red-600, #c62828); margin-top: .5rem; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SeparacionesLista {
  private readonly api = inject(SeparacionControllerService);
  private readonly router = inject(Router);
  private readonly avisos = inject(MessageService);

  protected readonly porPagina = POR_PAGINA;
  protected readonly filtros = FILTROS;
  protected readonly metodos = METODOS_PAGO;
  protected readonly opcionesDevolucion = [
    { valor: null, etiqueta: 'No se devuelve el adelanto' },
    ...METODOS_PAGO.map((m) => ({ valor: m.valor, etiqueta: 'Devolver en ' + m.etiqueta.toLowerCase() })),
  ];
  protected filtro: Filtro = 'EN_PLAZO';
  protected busqueda = '';

  protected readonly filas = signal<SeparacionResponse[]>([]);
  protected readonly total = signal(0);
  protected readonly primero = signal(0);
  protected readonly cargando = signal(false);
  protected readonly detalle = signal<SeparacionResponse | null>(null);
  protected readonly accion = signal<'abonar' | 'anular' | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly estado = estadoDe;
  protected readonly metodo = etiquetaMetodo;

  protected metodoAccion: MetodoPago = 'EFECTIVO';
  protected montoAccion: number | null = null;
  protected recibidoAccion: number | null = null;
  protected referenciaAccion = '';
  protected motivoAccion = '';
  protected devolucionAccion: MetodoPago | null = null;
  private clave = nuevaClave();
  private pagina = 0;

  protected filtrar(): void {
    this.pagina = 0;
    this.primero.set(0);
    void this.cargar();
  }

  protected async cargar(evento?: TableLazyLoadEvent): Promise<void> {
    if (evento) {
      this.pagina = Math.floor((evento.first ?? 0) / POR_PAGINA);
      this.primero.set(evento.first ?? 0);
    }
    this.cargando.set(true);
    try {
      const r = await this.api.separacionListar({
        ...parametrosDe(this.filtro), busqueda: this.busqueda.trim() || undefined, page: this.pagina, size: POR_PAGINA,
      });
      this.filas.set(r.content ?? []);
      this.total.set(r.totalElements ?? 0);
    } finally {
      this.cargando.set(false);
    }
  }

  protected async abrir(s: SeparacionResponse): Promise<void> {
    if (!s.id) return;
    this.accion.set(null);
    this.error.set(null);
    this.detalle.set(await this.api.separacionObtener({ id: s.id }));
  }

  protected cerrarDetalle(): void {
    this.detalle.set(null);
    this.accion.set(null);
  }

  protected iniciar(accion: 'abonar' | 'anular'): void {
    this.clave = nuevaClave();
    this.metodoAccion = 'EFECTIVO';
    this.montoAccion = null;
    this.recibidoAccion = null;
    this.referenciaAccion = '';
    this.motivoAccion = '';
    this.devolucionAccion = null;
    this.error.set(null);
    this.accion.set(accion);
  }

  protected async confirmarAccion(s: SeparacionResponse): Promise<void> {
    if (!s.id || this.ocupado()) return;
    const accion = this.accion();
    if (accion === 'abonar' && !(this.montoAccion && this.montoAccion > 0)) {
      this.error.set('Escribe el monto del abono.');
      return;
    }
    if (accion === 'anular' && !this.motivoAccion.trim()) {
      this.error.set('Escribe el motivo de la anulación.');
      return;
    }
    this.ocupado.set(true);
    this.error.set(null);
    const ctx = new HttpContext().set(SIN_AVISO, true);
    try {
      const r = accion === 'abonar'
        ? await this.api.separacionAbonar({
          id: s.id, 'Idempotency-Key': this.clave,
          body: {
            metodo: this.metodoAccion, monto: this.montoAccion!,
            montoRecibido: this.metodoAccion === 'EFECTIVO' && this.recibidoAccion ? this.recibidoAccion : undefined,
            referencia: this.metodoAccion !== 'EFECTIVO' ? this.referenciaAccion.trim() || undefined : undefined,
          },
        }, ctx)
        : await this.api.separacionAnular({
          id: s.id, 'If-Match': ifMatch(s.version),
          body: { motivo: this.motivoAccion.trim(), metodoDevolucion: this.devolucionAccion ?? undefined },
        }, ctx);
      this.avisos.add({ severity: 'success', summary: accion === 'abonar' ? 'Abono registrado' : 'Separación anulada', detail: r.numero });
      this.accion.set(null);
      this.detalle.set(r);
      void this.cargar();
    } catch (e) {
      this.error.set(mensajeDeError(e));
      if (esEdicionConcurrente(e)) await this.abrir(s);
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async extender(s: SeparacionResponse): Promise<void> {
    if (!s.id || this.ocupado()) return;
    this.ocupado.set(true);
    try {
      const r = await this.api.separacionExtender({ id: s.id, 'If-Match': ifMatch(s.version) });
      this.avisos.add({ severity: 'success', summary: `Plazo extendido`, detail: `${r.numero}: recoger hasta el ${r.vence?.split('-').reverse().join('/')}` });
      this.detalle.set(r);
      void this.cargar();
    } catch (e) {
      if (esEdicionConcurrente(e)) await this.abrir(s);
    } finally {
      this.ocupado.set(false);
    }
  }

  protected entregar(s: SeparacionResponse): void {
    void this.router.navigate(['/caja'], { queryParams: { separacion: s.id } });
  }

  protected async recibo(s: SeparacionResponse, formato: 'A4' | 'TICKET'): Promise<void> {
    if (!s.id) return;
    const pdf = await this.api.separacionRecibo({ id: s.id, formato });
    if (formato === 'TICKET') imprimirPdf(pdf); else abrirPdf(pdf);
  }
}
