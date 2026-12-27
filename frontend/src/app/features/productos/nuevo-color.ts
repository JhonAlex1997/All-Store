import { afterNextRender, ChangeDetectionStrategy, Component, inject, Injector, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ButtonModule } from 'primeng/button';
import { InputTextModule } from 'primeng/inputtext';

import { ColorResponse } from '../../core/api/models/color-response';
import { ColorControllerService } from '../../core/api/services/color-controller.service';
import { abreviaturaColor } from './abreviatura-color';

/** Crea un color sin salir de la ventana donde se eligen: nombre y abreviatura, que se propone sola. */
@Component({
  selector: 'as-nuevo-color',
  imports: [FormsModule, ButtonModule, InputTextModule],
  template: `
    @if (abierto()) {
      <div class="caja" (keydown.escape)="$event.stopPropagation(); abierto.set(false)">
        <div class="as-campo nombre">
          <label for="nc-nombre">Nuevo color</label>
          <input pInputText id="nc-nombre" [ngModel]="nombre" (ngModelChange)="escribir($event)" [ngModelOptions]="{ standalone: true }"
                 maxlength="50" placeholder="Ej. Azul oscuro" autocomplete="off" (keydown.enter)="$event.preventDefault(); crear()" />
        </div>
        <div class="as-campo abrev">
          <label for="nc-codigo">Abreviatura</label>
          <input pInputText id="nc-codigo" [(ngModel)]="codigo" (ngModelChange)="propuesto = false" [ngModelOptions]="{ standalone: true }"
                 maxlength="10" class="mayus" autocomplete="off" (keydown.enter)="$event.preventDefault(); crear()" />
        </div>
        <p-button label="Agregar" icon="pi pi-check" size="small" [loading]="guardando()" (onClick)="crear()" />
        <p-button icon="pi pi-times" [text]="true" severity="secondary" size="small" ariaLabel="Cancelar" (onClick)="abierto.set(false)" />
        @if (error()) { <small class="as-error">{{ error() }}</small> }
        @else { <small class="as-ayuda">La abreviatura va en el SKU de cada prenda.</small> }
      </div>
    } @else {
      <button type="button" class="abrir" (click)="abrir()"><i class="pi pi-plus" aria-hidden="true"></i> Nuevo color</button>
    }
  `,
  styles: `
    .abrir { padding: .4rem .7rem; border: 1px dashed var(--as-rosa-fuerte); border-radius: 99px; background: none; cursor: pointer;
             color: var(--as-rosa-fuerte); font-family: inherit; font-weight: 600; font-size: 13px; }
    .abrir i { font-size: 11px; }
    .caja { display: flex; flex-wrap: wrap; align-items: flex-end; gap: .5rem; padding: .7rem; border: 1px solid var(--as-borde); border-radius: 10px; }
    .nombre { flex: 1 1 180px; }
    .abrev { flex: 0 1 110px; }
    input { width: 100%; }
    .mayus { text-transform: uppercase; }
    small { flex-basis: 100%; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NuevoColor {
  private readonly api = inject(ColorControllerService);
  private readonly injector = inject(Injector);

  /** Los que ya existen, para no repetir nombre ni abreviatura. */
  readonly colores = input.required<ColorResponse[]>();
  readonly creado = output<ColorResponse>();

  protected readonly abierto = signal(false);
  protected readonly guardando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected nombre = '';
  protected codigo = '';
  /** La abreviatura sigue al nombre hasta que se escribe una a mano. */
  protected propuesto = true;

  protected abrir(): void {
    this.nombre = '';
    this.codigo = '';
    this.propuesto = true;
    this.error.set(null);
    this.abierto.set(true);
    afterNextRender(() => document.getElementById('nc-nombre')?.focus(), { injector: this.injector });
  }

  protected escribir(nombre: string): void {
    this.nombre = nombre;
    this.error.set(null);
    if (this.propuesto) this.codigo = abreviaturaColor(nombre, this.colores().map((c) => c.codigo ?? ''));
  }

  protected async crear(): Promise<void> {
    if (this.guardando()) return;
    const nombre = this.nombre.trim();
    const codigo = this.codigo.trim().toUpperCase();
    if (!nombre) return this.error.set('Escribe el nombre del color.');
    if (!/^[A-Z0-9]+$/.test(codigo)) return this.error.set('La abreviatura solo lleva letras (sin tildes ni ñ) y números.');
    this.guardando.set(true);
    try {
      const color = await this.api.colorCrear({ body: { nombre, codigo, activo: true } });
      this.abierto.set(false);
      this.creado.emit(color);
    } catch {
      // El aviso con el motivo (nombre o abreviatura repetidos) ya lo muestra el interceptor.
    } finally {
      this.guardando.set(false);
    }
  }
}
