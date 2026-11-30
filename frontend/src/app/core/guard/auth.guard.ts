import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { catchError, map, of } from 'rxjs';
import { AuthUserDto } from '../model/auth-user.dto';
import { SessionService } from '../service/session.service';

export const CHANGE_PASSWORD_URL = '/auth/change-password';
const LOGIN_URL = '/auth/login';

/**
 * Allows navigation when a session exists, restoring it from the refresh cookie after a reload. A user whose password is
 * temporary can only reach the change-password page until they pick a new one.
 */
export const authGuard: CanActivateFn = (_route, state) => {
  const session = inject(SessionService);
  const router = inject(Router);

  const decide = (user: AuthUserDto) =>
    user.mustChangePassword && !state.url.startsWith(CHANGE_PASSWORD_URL) ? router.parseUrl(CHANGE_PASSWORD_URL) : true;

  const current = session.user();
  if (current) {
    return decide(current);
  }
  return session.refresh().pipe(
    map(decide),
    catchError(() => of(router.parseUrl(LOGIN_URL))),
  );
};
