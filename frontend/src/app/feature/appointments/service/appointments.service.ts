import { HttpClient, HttpContext, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { forkJoin, map, Observable } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { SKIP_LOADER } from '@/core/interceptor/loader.interceptor';
import {
  AgendaDto,
  AppointmentDto,
  AppointmentsRange,
  AvailabilityDto,
  BookableServiceDto,
  CancelAppointmentRequestDto,
  CancellationReasonDto,
  CreateAppointmentRequestDto,
  CUSTOMER_SEARCH_LIMIT,
  CustomerOptionDto,
} from '../models/appointment.dto';
import { addDays, dateKey, splitRange } from '../utils/calendar-date.util';

const ADMIN_URL = `${environment.apiBaseUrl}/api/admin`;

// Callers render their own skeletons, so the full-screen loader stays out of period navigation.
const ownLoading = () => new HttpContext().set(SKIP_LOADER, true);

@Injectable({ providedIn: 'root' })
export class AppointmentsService {
  private readonly http = inject(HttpClient);

  /**
   * Appointments of the half-open range [from, to). The agenda covers at most 31 days per call and a month grid shows up to 42,
   * so long ranges are asked in pieces and joined. Dates are the shop's calendar days.
   */
  findByDateRange(from: Date, to: Date): Observable<AppointmentsRange> {
    const requests = splitRange(from, to).map((piece) => {
      const params = new HttpParams().set('from', dateKey(piece.from)).set('to', dateKey(addDays(piece.to, -1)));
      return this.http.get<AgendaDto>(`${ADMIN_URL}/agenda`, { params, context: ownLoading() });
    });
    return forkJoin(requests).pipe(
      map((agendas) => ({
        timeZone: agendas[0]?.timeZone ?? '',
        appointments: agendas.flatMap((agenda) => agenda.days.flatMap((day) => day.appointments)),
      })),
    );
  }

  /** Only once the appointment has started. */
  complete(id: number): Observable<AppointmentDto> {
    return this.http.post<AppointmentDto>(`${ADMIN_URL}/appointments/${id}/complete`, null, { context: ownLoading() });
  }

  /** Only once the appointment has started. */
  noShow(id: number): Observable<AppointmentDto> {
    return this.http.post<AppointmentDto>(`${ADMIN_URL}/appointments/${id}/no-show`, null, { context: ownLoading() });
  }

  /** The shop always says why; the customer is not messaged. */
  cancel(id: number, request: CancelAppointmentRequestDto): Observable<AppointmentDto> {
    return this.http.post<AppointmentDto>(`${ADMIN_URL}/appointments/${id}/cancel`, request, { context: ownLoading() });
  }

  cancellationReasons(): Observable<CancellationReasonDto[]> {
    return this.http.get<CancellationReasonDto[]>(`${ADMIN_URL}/cancellation-reasons`, { context: ownLoading() });
  }

  /** The shop books for a customer who came in or called: the slot is held and confirmed at once. */
  create(request: CreateAppointmentRequestDto): Observable<AppointmentDto> {
    return this.http.post<AppointmentDto>(`${ADMIN_URL}/appointments`, request, { context: ownLoading() });
  }

  /** A few customers whose name or phone contains `query` (all of them, alphabetically, when it is empty). */
  searchCustomers(query: string): Observable<CustomerOptionDto[]> {
    const params = new HttpParams().set('q', query.trim()).set('limit', CUSTOMER_SEARCH_LIMIT);
    return this.http.get<CustomerOptionDto[]>(`${ADMIN_URL}/customers/search`, { params, context: ownLoading() });
  }

  /** Every service, the inactive ones included: the form only offers the active ones. */
  services(): Observable<BookableServiceDto[]> {
    return this.http.get<BookableServiceDto[]>(`${ADMIN_URL}/services`, { context: ownLoading() });
  }

  /** The free starts of one service on one shop day (`YYYY-MM-DD`). */
  availability(date: string, serviceCode: string): Observable<AvailabilityDto> {
    const params = new HttpParams().set('date', date).set('service', serviceCode);
    return this.http.get<AvailabilityDto>(`${ADMIN_URL}/availability`, { params, context: ownLoading() });
  }
}
