import { Routes } from '@angular/router';

export const routes: Routes = [
  { path: '', loadComponent: () => import('./separaciones-lista').then((m) => m.SeparacionesLista) },
];
