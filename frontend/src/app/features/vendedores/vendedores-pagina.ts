import { HttpContext } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { DialogModule } from 'primeng/dialog';
import { InputNumberModule } from 'primeng/inputnumber';
import { InputTextModule } from 'primeng/inputtext';
import { TableModule } from 'primeng/table';
import { TagModule } from 'primeng/tag';
import { ToggleSwitchModule } from 'primeng/toggleswitch';

import { VendedorResponse } from '../../core/api/models/vendedor-response';
import { VendedorControllerService } from '../../core/api/services/vendedor-controller.service';
import { mensajeDeError } from '../../core/http/error-api';
import { SIN_AVISO } from '../../core/http/errores.interceptor';
import { esEdicionConcurrente, ifMatch } from '../../core/http/version';

/**
 * Vendedores: quien atiende al cliente (distinto de quien cobra) y su porcentaje de comisión. Se eligen
 * en el punto de venta y su comisión sale en Reportes → Comisiones. No necesitan usuario del sistema.
 */
@Component({
  selector: 'as-vendedores-pagina',
  imports: [FormsModule, ButtonModule, DialogModule, InputNumberModule, InputTextModule, TableModule, TagModule,
    ToggleSwitchModule],
  template: `
    <div class="as-pagina-titulo">
      <div>
        <h1>Vendedores</h1>
        <div class="as-sub">Quien atiende al cliente y gana comisión. Se elige al cobrar en el punto de venta; su comisión
          sale en Reportes → Comisiones. No necesitan usuario del sistema.</div>
      </div>
      <span style="flex:1"></span>
      <p-button label="Nuevo vendedor" icon="pi pi-plus" (onClick)="abrir()" />
    </div>

    <div class="as-tarjeta">
      <p-table [value]="vendedores()" [loading]="cargando()" dataKey="id" styleClass="p-datatable-sm">
        <ng-template #header>
          <tr><th>Nombre</th><th style="width: 140px">Documento</th><th style="width: 130px" class="d">Comisión</th>
            <th style="width: 110px">Estado</th><th style="width: 60px"></th></tr>
        </ng-template>
        <ng-template #body let-v>
          <tr [class.inactivo]="!v.activo">
            <td><b>{{ v.nombre }}</b></td>
            <td class="as-sutil">{{ v.documento || '—' }}</td>
            <td class="d">{{ v.porcentajeComision }} %</td>
            <td><p-tag [value]="v.activo ? 'Activo' : 'Inactivo'" [severity]="v.activo ? 'success' : 'secondary'" /></td>
            <td><p-button icon="pi pi-pencil" [text]="true" severity="secondary" size="small" (onClick)="abrir(v)"
                          ariaLabel="Editar vendedor" /></td>
          </tr>
        </ng-template>
        <ng-template #emptymessage>
          <tr><td colspan="5" class="as-vacio">Aún no hay vendedores. Agrega a quienes atienden en la tienda.</td></tr>
        </ng-template>
      </p-table>
    </div>

    <p-dialog [visible]="dialogo()" (visibleChange)="dialogo.set($event)" [modal]="true" [draggable]="false"
              [header]="editando()?.id ? 'Editar vendedor' : 'Nuevo vendedor'" [style]="{ width: 'min(440px, 96vw)' }">
      <div class="campos">
        <label for="nombre">Nombre</label>
        <input pInputText id="nombre" [(ngModel)]="nombre" maxlength="120" placeholder="Ej. Rosa Quispe" />
        <label for="documento">DNI (opcional)</label>
        <input pInputText id="documento" [(ngModel)]="documento" maxlength="15" inputmode="numeric" />
        <label for="comision">Comisión</label>
        <p-inputnumber inputId="comision" [(ngModel)]="comision" [min]="0" [max]="100" [minFractionDigits]="0"
                       [maxFractionDigits]="2" suffix=" %" />
        <small class="as-ayuda">Porcentaje de lo que vende (con IGV) menos sus devoluciones. 0 si no gana comisión.</small>
        <label class="fila"><p-toggleswitch [(ngModel)]="activo" /> Activo (aparece en el punto de venta)</label>
        @if (error(); as e) { <small class="error">{{ e }}</small> }
      </div>
      <ng-template #footer>
        <p-button label="Cancelar" [text]="true" severity="secondary" (onClick)="dialogo.set(false)" />
        <p-button label="Guardar" icon="pi pi-check" [loading]="guardando()" (onClick)="guardar()" />
      </ng-template>
    </p-dialog>
  `,
  styles: `
    .d { text-align: right; }
    .inactivo td { opacity: .6; }
    .campos { display: flex; flex-direction: column; gap: .4rem;
      label { font-size: 13px; font-weight: 600; margin-top: .4rem; }
      .fila { display: flex; align-items: center; gap: .5rem; font-weight: 400; }
      .error { color: var(--p-red-600, #c62828); } }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class VendedoresPagina implements OnInit {
  private readonly api = inject(VendedorControllerService);
  private readonly avisos = inject(MessageService);

  protected readonly vendedores = signal<VendedorResponse[]>([]);
  protected readonly cargando = signal(true);
  protected readonly dialogo = signal(false);
  protected readonly editando = signal<VendedorResponse | null>(null);
  protected readonly guardando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected nombre = '';
  protected documento = '';
  protected comision: number | null = 0;
  protected activo = true;

  async ngOnInit(): Promise<void> {
    await this.cargar();
  }

  protected abrir(v?: VendedorResponse): void {
    this.editando.set(v ?? null);
    this.nombre = v?.nombre ?? '';
    this.documento = v?.documento ?? '';
    this.comision = v?.porcentajeComision ?? 0;
    this.activo = v?.activo ?? true;
    this.error.set(null);
    this.dialogo.set(true);
  }

  protected async guardar(): Promise<void> {
    if (this.guardando()) return;
    if (this.nombre.trim().length < 2) {
      this.error.set('Escribe el nombre del vendedor.');
      return;
    }
    const body = {
      nombre: this.nombre.trim(),
      documento: this.documento.trim() || undefined,
      porcentajeComision: this.comision ?? 0,
      activo: this.activo,
    };
    const v = this.editando();
    this.guardando.set(true);
    this.error.set(null);
    try {
      const ctx = new HttpContext().set(SIN_AVISO, true);
      const r = v?.id
        ? await this.api.vendedorActualizar({ id: v.id, 'If-Match': ifMatch(v.version), body }, ctx)
        : await this.api.vendedorCrear({ body }, ctx);
      this.avisos.add({ severity: 'success', summary: v?.id ? 'Vendedor actualizado' : 'Vendedor creado', detail: r.nombre });
      this.dialogo.set(false);
      await this.cargar();
    } catch (e) {
      this.error.set(mensajeDeError(e));
      if (esEdicionConcurrente(e)) await this.cargar();
    } finally {
      this.guardando.set(false);
    }
  }

  private async cargar(): Promise<void> {
    this.cargando.set(true);
    try {
      this.vendedores.set(await this.api.vendedorListar({}));
    } finally {
      this.cargando.set(false);
    }
  }
}
