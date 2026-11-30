import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../../environments/environment';
import { CustomersService } from './customers.service';

const ADMIN_URL = `${environment.apiBaseUrl}/api/admin`;

describe('CustomersService', () => {
  let service: CustomersService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(CustomersService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('asks the first page without cursor or search', () => {
    service.list('', null).subscribe();

    const req = http.expectOne((r) => r.url === `${ADMIN_URL}/customers`);
    expect(req.request.params.get('limit')).toBe('20');
    expect(req.request.params.has('cursor')).toBe(false);
    expect(req.request.params.has('q')).toBe(false);
    req.flush({ items: [], nextCursor: null });
  });

  it('sends the search as q and continues from the cursor', () => {
    service.list('Ana', '123456789').subscribe();

    const req = http.expectOne((r) => r.url === `${ADMIN_URL}/customers`);
    expect(req.request.params.get('q')).toBe('Ana');
    expect(req.request.params.get('cursor')).toBe('123456789');
    req.flush({ items: [], nextCursor: null });
  });

  it('lists the blocked numbers with the same cursor', () => {
    service.blocked('88888888').subscribe();

    const req = http.expectOne((r) => r.url === `${ADMIN_URL}/blacklist`);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('cursor')).toBe('88888888');
    req.flush({ items: [], nextCursor: null });
  });

  it('blocks by phone with the reason', () => {
    service.block({ phone: '5215512345678', name: 'Ana', reason: 'No se presentó' }).subscribe();

    const req = http.expectOne(`${ADMIN_URL}/blacklist`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ phone: '5215512345678', name: 'Ana', reason: 'No se presentó' });
  });

  it('unblocks by the blacklist entry id', () => {
    service.unblock(7).subscribe();

    const req = http.expectOne(`${ADMIN_URL}/blacklist/7`);
    expect(req.request.method).toBe('DELETE');
  });

  it('anonymizes a customer with a POST', () => {
    service.anonymize(3).subscribe();

    expect(http.expectOne(`${ADMIN_URL}/customers/3/anonymize`).request.method).toBe('POST');
  });
});
