import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../../environments/environment';
import { PriceCatalogService } from './price-catalog.service';

const URL = `${environment.apiBaseUrl}/api/admin/services`;

describe('PriceCatalogService', () => {
  let service: PriceCatalogService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(PriceCatalogService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lists every service, the inactive ones included', () => {
    service.list().subscribe();
    expect(http.expectOne(URL).request.method).toBe('GET');
  });

  it('creates with code, name, whole-peso price and duration', () => {
    const body = { code: 'HAIRCUT', name: 'Corte', price: 150, durationMinutes: 30 };
    service.create(body).subscribe();

    const req = http.expectOne(URL);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(body);
  });

  it('patches only the fields it is given', () => {
    service.update(4, { active: false }).subscribe();

    const req = http.expectOne(`${URL}/4`);
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ active: false });
  });
});
