import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../../environments/environment';
import { SettingsService } from './settings.service';

const ADMIN_URL = `${environment.apiBaseUrl}/api/admin`;

describe('SettingsService', () => {
  let service: SettingsService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(SettingsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('replaces the hours of one weekday with PUT', () => {
    const body = { opensAt: '09:00', closesAt: '18:00', breakStartsAt: '14:00', breakEndsAt: '15:00' };
    service.setHours(1, body).subscribe();

    const req = http.expectOne(`${ADMIN_URL}/hours/1`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual(body);
  });

  it('closes a weekday with DELETE', () => {
    service.closeDay(0).subscribe();
    expect(http.expectOne(`${ADMIN_URL}/hours/0`).request.method).toBe('DELETE');
  });

  it('pages the blocks by cursor', () => {
    service.blocks('2026-12-01T10:00:00Z|5').subscribe();

    const req = http.expectOne((r) => r.url === `${ADMIN_URL}/time-blocks`);
    expect(req.request.params.get('limit')).toBe('20');
    expect(req.request.params.get('cursor')).toBe('2026-12-01T10:00:00Z|5');
  });

  it('creates and removes a block', () => {
    service.createBlock({ startsAt: '2026-12-24T15:00:00.000Z', endsAt: '2026-12-25T15:00:00.000Z', reason: 'Vacaciones' }).subscribe();
    expect(http.expectOne(`${ADMIN_URL}/time-blocks`).request.method).toBe('POST');

    service.removeBlock(3).subscribe();
    expect(http.expectOne(`${ADMIN_URL}/time-blocks/3`).request.method).toBe('DELETE');
  });

  it('updates only the profile fields given', () => {
    service.updateProfile({ name: 'Barbería Ana' }).subscribe();

    const req = http.expectOne(`${ADMIN_URL}/settings/profile`);
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ name: 'Barbería Ana' });
  });
});
