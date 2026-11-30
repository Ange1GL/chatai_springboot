import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../../environments/environment';
import { UsersService } from './users.service';

const URL = `${environment.apiBaseUrl}/api/admin/users`;

describe('UsersService', () => {
  let service: UsersService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(UsersService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lists by cursor', () => {
    service.list('ana@example.com').subscribe();

    const req = http.expectOne((r) => r.url === URL);
    expect(req.request.params.get('limit')).toBe('20');
    expect(req.request.params.get('cursor')).toBe('ana@example.com');
  });

  it('creates with the temporary password', () => {
    const body = { email: 'ana@example.com', fullName: 'Ana', role: 'ADMIN' as const, temporaryPassword: 'Tmp-password-1234' };
    service.create(body).subscribe();

    const req = http.expectOne(URL);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(body);
  });

  it('patches only the fields it is given', () => {
    service.update(3, { active: false }).subscribe();

    const req = http.expectOne(`${URL}/3`);
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ active: false });
  });

  it('resets the password with a temporary one', () => {
    service.resetPassword(3, 'Tmp-password-1234').subscribe();

    const req = http.expectOne(`${URL}/3/reset-password`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ temporaryPassword: 'Tmp-password-1234' });
  });
});
