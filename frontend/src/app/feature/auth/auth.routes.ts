import { Routes } from '@angular/router';
import { authGuard } from '@/core/guard/auth.guard';

export const AUTH_ROUTES: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'login' },
  {
    path: 'login',
    loadComponent: () => import('./page/login-page/login-page.component').then((m) => m.LoginPageComponent),
  },
  {
    path: 'change-password',
    canActivate: [authGuard],
    loadComponent: () =>
      import('./page/change-password-page/change-password-page.component').then((m) => m.ChangePasswordPageComponent),
  },
];
