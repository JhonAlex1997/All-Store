import { HttpContext } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { InputTextModule } from 'primeng/inputtext';
import { TooltipModule } from 'primeng/tooltip';

import { DireccionResponse } from '../../core/api/models/direccion-response';
import { ClienteControllerService } from '../../core/api/services/cliente-controller.service';
import { mensajeDeError } from '../../core/http/error-api';
import { SIN_AVISO } from '../../core/http/errores.interceptor';
import { nuevaClave } from '../../core/http/idempotencia.interceptor';
import { ifMatch } from '../../core/http/version';

const sinAviso = () => new HttpContext().set(SIN_AVISO, true);

/**
 * Direcciones de entrega de un cliente (sus tiendas, almacenes o la casa de quien recibe). La dirección
 * fiscal sigue siendo la del cliente; estas se eligen al vender y en la guía de remisión.
 */
@Component({
  selector: 'as-direcciones-cliente',
  imports: [FormsModule, ButtonModule, InputTextModule, TooltipModule],
  template: `
    <div class="cabecera">
      <h3>Direcciones de entrega</h3>
      @if (!formulario()) {
        <p-button label="Agregar" icon="pi pi-plus" size="small" [text]="true" (onClick)="nueva()" />
      }
    </div>

    @for (d of direcciones(); track d.id) {
      <div class="direccion">
        <i class="pi pi-map-marker" aria-hidden="true"></i>
        <div class="texto">
          <b>{{ d.nombre }}</b>
          <span>{{ d.direccion }}@if (d.ubigeo) { <span class="as-sutil"> · ubigeo {{ d.ubigeo }}</span> }</span>
          @if (d.referencia || d.contacto || d.telefono) {
            <small class="as-sutil">{{ [d.referencia, d.contacto, d.telefono].filter(esTexto).join(' · ') }}</small>
          }
        </div>
        <p-button icon="pi pi-pencil" [text]="true" severity="secondary" size="small" (onClick)="editar(d)"
                  pTooltip="Editar" ariaLabel="Editar dirección" />
        <p-button icon="pi pi-trash" [text]="true" severity="secondary" size="small" (onClick)="quitar(d)"
                  pTooltip="Quitar" ariaLabel="Quitar dirección" [loading]="quitando() === d.id" />
      </div>
    } @empty {
      @if (!formulario()) {
        <p class="as-sutil vacio">{{ cargando() ? 'Cargando…' : 'Sin direcciones de entrega: se usa la dirección del cliente.' }}</p>
      }
    }

    @if (formulario()) {
      <div class="formulario">
        <div class="as-rejilla dos">
          <div class="as-campo">
            <label for="d-nombre">Nombre</label>
            <input pInputText id="d-nombre" [(ngModel)]="nombre" maxlength="60" placeholder="Tienda Gamarra, Almacén…" />
          </div>
          <div class="as-campo">
            <label for="d-ubigeo">Ubigeo <span class="as-sutil">(para la guía)</span></label>
            <input pInputText id="d-ubigeo" [(ngModel)]="ubigeo" maxlength="6" inputmode="numeric" placeholder="150115" />
          </div>
          <div class="as-campo ancho">
            <label for="d-direccion">Dirección</label>
            <input pInputText id="d-direccion" [(ngModel)]="direccion" maxlength="250" />
          </div>
          <div class="as-campo ancho">
            <label for="d-referencia">Referencia <span class="as-sutil">(opcional)</span></label>
            <input pInputText id="d-referencia" [(ngModel)]="referencia" maxlength="150" placeholder="Galería, stand, piso…" />
          </div>
          <div class="as-campo">
            <label for="d-contacto">Quién recibe <span class="as-sutil">(opcional)</span></label>
            <input pInputText id="d-contacto" [(ngModel)]="contacto" maxlength="100" />
          </div>
          <div class="as-campo">
            <label for="d-telefono">Celular <span class="as-sutil">(opcional)</span></label>
            <input pInputText id="d-telefono" [(ngModel)]="telefono" maxlength="20" inputmode="tel" />
          </div>
        </div>
        @if (error()) { <p class="error" role="alert"><i class="pi pi-exclamation-circle" aria-hidden="true"></i> {{ error() }}</p> }
        <div class="botones">
          <p-button label="Cancelar" [text]="true" severity="secondary" size="small" (onClick)="formulario.set(null)" />
          <p-button [label]="formulario() === 'nueva' ? 'Agregar dirección' : 'Guardar dirección'" icon="pi pi-check" size="small"
                    [loading]="guardando()" (onClick)="guardar()" />
        </div>
      </div>
    }
  `,
  styles: `
    :host { display: block; margin-top: 1rem; }
    .cabecera { display: flex; align-items: center; justify-content: space-between; }
    h3 { font-size: .8rem; text-transform: uppercase; letter-spacing: .07em; color: var(--as-texto-suave); margin: .25rem 0 .5rem; }
    .direccion { display: flex; align-items: flex-start; gap: .5rem; padding: .45rem .3rem; border-bottom: 1px solid var(--as-borde);
      font-size: 13.5px; > i { color: var(--as-texto-suave); margin-top: .2rem; } }
    .texto { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: .1rem; }
    .vacio { font-size: 13px; margin: 0 0 .5rem; }
    .formulario { border: 1px solid var(--as-borde); border-radius: 10px; padding: .75rem; margin-top: .5rem; }
    .dos { grid-template-columns: repeat(2, minmax(0, 1fr)); .ancho { grid-column: 1 / -1; } }
    .botones { display: flex; justify-content: flex-end; gap: .4rem; margin-top: .6rem; }
    .error { color: #c23131; font-size: 13px; margin: .5rem 0 0; }
    @media (max-width: 560px) { .dos { grid-template-columns: minmax(0, 1fr); } }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DireccionesCliente {
  private readonly api = inject(ClienteControllerService);
  private readonly avisos = inject(MessageService);

  readonly clienteId = input.required<number>();

  protected readonly direcciones = signal<DireccionResponse[]>([]);
  protected readonly cargando = signal(false);
  protected readonly formulario = signal<DireccionResponse | 'nueva' | null>(null);
  protected readonly guardando = signal(false);
  protected readonly quitando = signal<number | null>(null);
  protected readonly error = signal<string | null>(null);
  protected nombre = '';
  protected direccion = '';
  protected ubigeo = '';
  protected referencia = '';
  protected contacto = '';
  protected telefono = '';
  private claveOperacion = nuevaClave();

  protected readonly esTexto = (t?: string | null): boolean => !!t;

  constructor() {
    effect(() => void this.cargar(this.clienteId()));
  }

  private async cargar(clienteId: number): Promise<void> {
    this.cargando.set(true);
    this.formulario.set(null);
    try {
      this.direcciones.set(await this.api.clienteDirecciones({ id: clienteId }, sinAviso()));
    } catch {
      this.direcciones.set([]);
    } finally {
      this.cargando.set(false);
    }
  }

  protected nueva(): void {
    this.nombre = this.direccion = this.ubigeo = this.referencia = this.contacto = this.telefono = '';
    this.claveOperacion = nuevaClave();
    this.error.set(null);
    this.formulario.set('nueva');
  }

  protected editar(d: DireccionResponse): void {
    this.nombre = d.nombre ?? '';
    this.direccion = d.direccion ?? '';
    this.ubigeo = d.ubigeo ?? '';
    this.referencia = d.referencia ?? '';
    this.contacto = d.contacto ?? '';
    this.telefono = d.telefono ?? '';
    this.error.set(null);
    this.formulario.set(d);
  }

  protected async guardar(): Promise<void> {
    const f = this.formulario();
    if (!f || this.guardando()) return;
    const problema = this.nombre.trim().length < 2 ? 'Ponle un nombre (Tienda Gamarra, Almacén…).'
      : this.direccion.trim().length < 5 ? 'Escribe la dirección.'
      : this.ubigeo.trim() && !/^\d{6}$/.test(this.ubigeo.trim()) ? 'El ubigeo tiene 6 dígitos (ej. 150115).' : null;
    if (problema) {
      this.error.set(problema);
      return;
    }
    const body = {
      nombre: this.nombre.trim(),
      direccion: this.direccion.trim(),
      ubigeo: this.ubigeo.trim() || undefined,
      referencia: this.referencia.trim() || undefined,
      contacto: this.contacto.trim() || undefined,
      telefono: this.telefono.trim() || undefined,
    };
    this.guardando.set(true);
    this.error.set(null);
    try {
      const id = this.clienteId();
      if (f === 'nueva') {
        await this.api.clienteCrearDireccion({ id, 'Idempotency-Key': this.claveOperacion, body }, sinAviso());
      } else {
        await this.api.clienteActualizarDireccion({ id, direccionId: f.id!, 'If-Match': ifMatch(f.version), body }, sinAviso());
      }
      this.avisos.add({ severity: 'success', summary: f === 'nueva' ? 'Dirección agregada' : 'Dirección actualizada', detail: body.nombre });
      await this.cargar(id);
    } catch (e) {
      this.error.set(mensajeDeError(e));
    } finally {
      this.guardando.set(false);
    }
  }

  protected async quitar(d: DireccionResponse): Promise<void> {
    if (this.quitando()) return;
    this.quitando.set(d.id!);
    try {
      await this.api.clienteQuitarDireccion({ id: this.clienteId(), direccionId: d.id! });
      this.direcciones.update((ds) => ds.filter((x) => x.id !== d.id));
      this.avisos.add({ severity: 'success', summary: 'Dirección quitada', detail: 'Las ventas ya hechas conservan la dirección.' });
    } finally {
      this.quitando.set(null);
    }
  }
}
