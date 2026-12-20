import { Routes } from '@angular/router';

export const routes: Routes = [
  { path: '', loadComponent: () => import('./vendedores-pagina').then((m) => m.VendedoresPagina) },
];
