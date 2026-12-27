import { HttpContext } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';

import { RespaldoResponse } from '../../core/api/models/respaldo-response';
import { RespaldoControllerService } from '../../core/api/services/respaldo-controller.service';
import { mensajeDeError } from '../../core/http/error-api';
import { SIN_AVISO } from '../../core/http/errores.interceptor';
import { FechaLimaPipe } from '../../shared/formato/fecha-lima.pipe';
import { descargar } from '../../shared/impresion/descargar';

const A_LA_VISTA = 5;

/** Copias de seguridad de la base de datos: cuándo fue la última, hacer una ahora y descargarlas. */
@Component({
  selector: 'as-respaldos',
  imports: [ButtonModule, FechaLimaPipe],
  template: `
    <section class="as-tarjeta">
      <div class="cabeza">
        <h2><i class="pi pi-save" aria-hidden="true"></i> Copias de seguridad</h2>
        <span class="as-espacio"></span>
        <p-button label="Hacer una ahora" icon="pi pi-plus" size="small" severity="secondary" [outlined]="true"
                  [loading]="creando()" [disabled]="!estado()" (onClick)="crear()" />
      </div>
      @if (error()) { <p class="aviso mal" role="alert">{{ error() }}</p> }
      @if (estado(); as e) {
        @if (e.error) { <p class="aviso mal" role="alert"><b>La última copia falló.</b> {{ e.error }}</p> }
        @if (e.errorSegundaCarpeta) { <p class="aviso">{{ e.errorSegundaCarpeta }}</p> }
        @if (e.errorSubida) { <p class="aviso mal" role="alert"><b>{{ e.errorSubida }}.</b> Si el servidor se pierde, se pierden también las copias.</p> }
        @if (!e.segundaCarpeta && !e.seSuben) {
          <p class="aviso">Las copias están solo en este equipo: si falla su disco, se pierden con la base. Pide a soporte que configure una
            segunda carpeta (USB, Drive u OneDrive), o descarga una de vez en cuando.</p>
        }
        <p class="as-sutil resumen">
          {{ e.automaticas ? 'Se hacen solas cada ' + e.cadaHoras + ' horas.' : 'Las copias automáticas están apagadas.' }}
          Se guardan en {{ e.carpeta }}@if (e.segundaCarpeta) { y en {{ e.segundaCarpeta }} }.
          @if (e.ultimaSubida) { Subidas fuera del servidor: {{ e.ultimaSubida | fechaLima: 'fecha-hora' }}. } @else if (e.seSuben) { Todavía no se ha subido ninguna fuera del servidor. }
        </p>
        <ul>
          @for (c of visibles(); track c.nombre) {
            <li>
              <i class="pi pi-check-circle" aria-hidden="true"></i>
              <span>{{ c.fecha | fechaLima: 'fecha-hora' }}</span>
              <span class="as-sutil">{{ tamano(c.bytes) }}</span>
              <span class="as-espacio"></span>
              <p-button label="Descargar" icon="pi pi-download" size="small" [text]="true" [loading]="bajando() === c.nombre" (onClick)="bajar(c.nombre!)"
                        [ariaLabel]="'Descargar la copia ' + c.nombre" />
            </li>
          } @empty { <li class="as-vacio">Todavía no hay ninguna copia.</li> }
        </ul>
        @if ((e.copias?.length ?? 0) > corte) {
          <p-button [label]="todas() ? 'Ver menos' : 'Ver las ' + e.copias!.length" size="small" [text]="true" (onClick)="todas.set(!todas())" />
        }
      } @else if (!error()) { <p class="as-sutil">Cargando…</p> }
    </section>
  `,
  styles: `
    :host { display: block; margin-bottom: 1rem; }
    .cabeza { display: flex; align-items: center; gap: .6rem; flex-wrap: wrap; margin-bottom: .6rem; }
    h2 { font-size: .95rem; margin: 0; display: flex; align-items: center; gap: .4rem; i { color: var(--as-texto-suave); } }
    .aviso { margin: 0 0 .6rem; padding: .55rem .7rem; border-radius: 8px; background: #fff8e6; font-size: 13px; overflow-wrap: anywhere;
      &.mal { background: #fdecec; color: #9c2424; } }
    .resumen { font-size: 12.5px; margin: 0 0 .4rem; overflow-wrap: anywhere; }
    ul { list-style: none; margin: 0; padding: 0; }
    li { display: flex; align-items: center; gap: .7rem; padding: .25rem 0; border-bottom: 1px dashed var(--as-borde); font-size: 13.5px;
      > i { color: #2e7d4f; } }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Respaldos {
  private readonly api = inject(RespaldoControllerService);
  private readonly avisos = inject(MessageService);

  protected readonly corte = A_LA_VISTA;
  protected readonly estado = signal<RespaldoResponse | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly creando = signal(false);
  protected readonly bajando = signal<string | null>(null);
  protected readonly todas = signal(false);
  protected readonly visibles = computed(() => {
    const copias = this.estado()?.copias ?? [];
    return this.todas() ? copias : copias.slice(0, A_LA_VISTA);
  });

  constructor() {
    void this.cargar();
  }

  protected async crear(): Promise<void> {
    if (this.creando()) return;
    this.creando.set(true);
    try {
      await this.api.respaldoCrear(undefined, new HttpContext().set(SIN_AVISO, true));
      this.avisos.add({ severity: 'success', summary: 'Copia de seguridad lista', detail: 'Se hizo y se comprobó que se puede leer completa.' });
    } catch (e) {
      this.avisos.add({ severity: 'error', summary: 'No se pudo', detail: mensajeDeError(e), life: 9000 });
    } finally {
      this.creando.set(false);
      await this.cargar();
    }
  }

  protected async bajar(nombre: string): Promise<void> {
    if (this.bajando()) return;
    this.bajando.set(nombre);
    try {
      descargar(await this.api.respaldoDescargar({ nombre }, new HttpContext().set(SIN_AVISO, true)), nombre);
    } catch (e) {
      this.avisos.add({ severity: 'error', summary: 'No se pudo descargar', detail: mensajeDeError(e), life: 7000 });
    } finally {
      this.bajando.set(null);
    }
  }

  protected tamano(bytes = 0): string {
    return bytes >= 1_048_576 ? `${(bytes / 1_048_576).toFixed(1)} MB` : `${Math.max(1, Math.round(bytes / 1024))} KB`;
  }

  private async cargar(): Promise<void> {
    try {
      this.estado.set(await this.api.respaldoEstado(undefined, new HttpContext().set(SIN_AVISO, true)));
      this.error.set(null);
    } catch (e) {
      this.error.set(mensajeDeError(e));
    }
  }
}
