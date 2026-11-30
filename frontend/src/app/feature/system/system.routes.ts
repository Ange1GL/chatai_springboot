import { Routes } from '@angular/router';

export const SYSTEM_ROUTES: Routes = [
  {
    path: '',
    loadComponent: () => import('./page/system-page/system-page.component').then((m) => m.SystemPageComponent),
  },
];
