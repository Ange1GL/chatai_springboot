import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../../environments/environment';
import { AgendaDto, AppointmentDto, AppointmentsRange } from '../models/appointment.dto';
import { AppointmentsService } from './appointments.service';

const ADMIN_URL = `${environment.apiBaseUrl}/api/admin`;

const appointment = (id: number): AppointmentDto => ({
  id,
  status: 'CONFIRMED',
  startsAt: '2026-10-20T15:00:00Z',
  endsAt: '2026-10-20T16:00:00Z',
  expiresAt: null,
  serviceCode: 'HAIRCUT',
  serviceName: 'Corte',
  price: 100,
  currency: 'MXN',
  durationMinutes: 60,
  customerId: 1,
  customerName: 'Ana',
  customerPhone: '5215512345678',
  cancelReason: null,
  cancelNote: null,
});

const agenda = (...ids: number[]): AgendaDto => ({
  timeZone: 'America/Mexico_City',
  days: [{ date: '2026-10-20', hours: null, appointments: ids.map(appointment), blocks: [], counts: {} }],
});

describe('AppointmentsService', () => {
  let http: HttpTestingController;
  let service: AppointmentsService;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(AppointmentsService);
  });

  afterEach(() => http.verify());

  it('asks the agenda with calendar days, the last one included', () => {
    let result: AppointmentsRange | undefined;
    service.findByDateRange(new Date(2026, 9, 19), new Date(2026, 9, 26)).subscribe((range) => (result = range));

    const req = http.expectOne((r) => r.url === `${ADMIN_URL}/agenda`);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('from')).toBe('2026-10-19');
    expect(req.request.params.get('to')).toBe('2026-10-25');
    req.flush(agenda(1, 2));

    expect(result?.timeZone).toBe('America/Mexico_City');
    expect(result?.appointments.map((a) => a.id)).toEqual([1, 2]);
  });

  it('joins the pieces when the range is longer than the 31 days the agenda allows', () => {
    let result: AppointmentsRange | undefined;
    service.findByDateRange(new Date(2026, 9, 1), new Date(2026, 10, 12)).subscribe((range) => (result = range));

    const requests = http.match((r) => r.url === `${ADMIN_URL}/agenda`);
    expect(requests.map((r) => [r.request.params.get('from'), r.request.params.get('to')])).toEqual([
      ['2026-10-01', '2026-10-31'],
      ['2026-11-01', '2026-11-11'],
    ]);
    requests[0]?.flush(agenda(1));
    requests[1]?.flush(agenda(2));

    expect(result?.appointments.map((a) => a.id)).toEqual([1, 2]);
  });

  it('completes and marks no-show with POSTs to their actions', () => {
    service.complete(4).subscribe();
    service.noShow(5).subscribe();

    expect(http.expectOne(`${ADMIN_URL}/appointments/4/complete`).request.method).toBe('POST');
    expect(http.expectOne(`${ADMIN_URL}/appointments/5/no-show`).request.method).toBe('POST');
  });

  it('searches customers with a trimmed query and the page size', () => {
    service.searchCustomers('  ana ').subscribe();

    const req = http.expectOne((r) => r.url === `${ADMIN_URL}/customers/search`);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('q')).toBe('ana');
    expect(req.request.params.get('limit')).toBe('10');
  });

  it('cancels with the reason and the note', () => {
    service.cancel(9, { reason: 'PERSONAL', note: 'Me enfermé' }).subscribe();

    const req = http.expectOne(`${ADMIN_URL}/appointments/9/cancel`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ reason: 'PERSONAL', note: 'Me enfermé' });
  });

  it('lists the cancellation reasons', () => {
    service.cancellationReasons().subscribe();
    expect(http.expectOne(`${ADMIN_URL}/cancellation-reasons`).request.method).toBe('GET');
  });

  it('books with phone, name, service and the chosen instant', () => {
    const body = { phone: '55 1234 5678', name: 'Ana', serviceCode: 'HAIRCUT', startsAt: '2026-11-30T16:00:00Z' };
    service.create(body).subscribe();

    const req = http.expectOne(`${ADMIN_URL}/appointments`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(body);
  });

  it('asks the free starts of one service on one day', () => {
    service.availability('2026-11-30', 'HAIRCUT').subscribe();

    const req = http.expectOne((r) => r.url === `${ADMIN_URL}/availability`);
    expect(req.request.params.get('date')).toBe('2026-11-30');
    expect(req.request.params.get('service')).toBe('HAIRCUT');
  });

  it('lists the services for the booking form', () => {
    service.services().subscribe();
    expect(http.expectOne(`${ADMIN_URL}/services`).request.method).toBe('GET');
  });
});
