import { Routes } from '@angular/router';
import { roleGuard } from '@/core/guard/role.guard';
import { ROLES } from '@/core/security/roles';

/** Every route needs USER_READ (ADMIN_ALL also passes); write actions are gated per button and by the backend. */
export const USERS_ROUTES: Routes = [
  {
    path: '',
    canActivate: [roleGuard(ROLES.SUPERADMIN)],
    children: [
      {
        path: '',
        pathMatch: 'full',
        loadComponent: () => import('./page/users-page/users-page.component').then((m) => m.UsersPageComponent),
      },
    ],
  },
];
