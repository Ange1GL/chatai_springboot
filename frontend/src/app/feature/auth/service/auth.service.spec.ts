import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { environment } from '../../../../environments/environment';
import { AuthUserDto } from '@/core/model/auth-user.dto';
import { SessionService } from '@/core/service/session.service';
import { AuthService } from './auth.service';

const USER: AuthUserDto = { id: 1, email: 'ana@test.com', fullName: 'Ana', role: 'ADMIN' as const, active: true, mustChangePassword: false };

describe('AuthService', () => {
  let service: AuthService;
  let session: SessionService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    service = TestBed.inject(AuthService);
    session = TestBed.inject(SessionService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('stores the user in the session after login', () => {
    service.login({ email: 'ana@test.com', password: 'secret' }).subscribe();

    const req = http.expectOne(`${environment.apiBaseUrl}/api/auth/login`);
    expect(req.request.method).toBe('POST');
    req.flush({ expiresIn: 900, user: USER });

    expect(session.user()).toEqual(USER);
    expect(session.isAuthenticated()).toBe(true);
  });
});
