import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { ActivatedRouteSnapshot, provideRouter, Router, RouterStateSnapshot, UrlTree } from '@angular/router';
import { MessageService } from 'primeng/api';
import { AuthUserDto } from '../model/auth-user.dto';
import { Role, ROLES } from '../security/roles';
import { SessionService } from '../service/session.service';
import { roleGuard } from './role.guard';

const user = (role: Role): AuthUserDto => ({ id: 1, email: 'ana@test.com', fullName: 'Ana', role, active: true, mustChangePassword: false });

describe('roleGuard', () => {
  const run = () =>
    TestBed.runInInjectionContext(() => roleGuard(ROLES.SUPERADMIN)({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot));

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideRouter([]), MessageService] });
  });

  it('allows a user holding the role', () => {
    TestBed.inject(SessionService).setUser(user(ROLES.SUPERADMIN));
    expect(run()).toBe(true);
  });

  it('redirects home and warns when the role is missing', () => {
    TestBed.inject(SessionService).setUser(user(ROLES.ADMIN));
    const add = vi.spyOn(TestBed.inject(MessageService), 'add');

    const result = run();

    expect((result as UrlTree).toString()).toBe(TestBed.inject(Router).parseUrl('/home').toString());
    expect(add).toHaveBeenCalledOnce();
  });

  it('denies when there is no session', () => {
    expect(run()).toBeInstanceOf(UrlTree);
  });
});
