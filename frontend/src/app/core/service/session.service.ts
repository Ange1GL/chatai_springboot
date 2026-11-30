import { HttpClient } from '@angular/common/http';
import { computed, inject, Injectable, signal } from '@angular/core';
import { Router } from '@angular/router';
import { finalize, Observable, shareReplay, switchMap, tap } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthUserDto } from '../model/auth-user.dto';
import { hasAnyRole, Role } from '../security/roles';

const AUTH_URL = `${environment.apiBaseUrl}/api/auth`;

/**
 * Holds the authenticated user. Tokens live in HttpOnly cookies managed by the backend,
 * so the client only keeps the user profile returned by login and GET /auth/me.
 */
@Injectable({ providedIn: 'root' })
export class SessionService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);

  private readonly userState = signal<AuthUserDto | null>(null);
  private refreshInFlight$: Observable<AuthUserDto> | null = null;

  readonly user = this.userState.asReadonly();
  readonly isAuthenticated = computed(() => this.userState() !== null);
  readonly role = computed<Role | null>(() => this.userState()?.role ?? null);

  /** Whether the current user holds any of `required` (SUPERADMIN always does). Hides UI; the backend still enforces. */
  hasAnyRole(required: readonly Role[]): boolean {
    return hasAnyRole(this.role(), required);
  }

  setUser(user: AuthUserDto): void {
    this.userState.set(user);
  }

  /**
   * Rotates the cookies and loads the user. The refresh answer carries no user, so GET /auth/me follows it.
   * A single call is shared between concurrent callers (guard, interceptor).
   */
  refresh(): Observable<AuthUserDto> {
    if (!this.refreshInFlight$) {
      this.refreshInFlight$ = this.http.post<unknown>(`${AUTH_URL}/refresh`, null).pipe(
        switchMap(() => this.http.get<AuthUserDto>(`${AUTH_URL}/me`)),
        tap((user) => this.setUser(user)),
        finalize(() => (this.refreshInFlight$ = null)),
        shareReplay({ bufferSize: 1, refCount: false }),
      );
    }
    return this.refreshInFlight$;
  }

  logout(): Observable<void> {
    return this.http.post<void>(`${AUTH_URL}/logout`, null).pipe(finalize(() => this.expire()));
  }

  /** Clears local state and sends the user to the login page. */
  expire(): void {
    this.userState.set(null);
    void this.router.navigateByUrl('/auth/login');
  }
}
