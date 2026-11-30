import { HttpClient, HttpContext, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { SKIP_LOADER } from '@/core/interceptor/loader.interceptor';
import { BlockedEntryDto, BlockedPageDto, BlockRequestDto, CustomerDto, CustomersPageDto, PAGE_LIMIT } from '../models/customer.dto';

// Every caller renders its own loading state (skeletons, button spinners).
const ownLoading = () => new HttpContext().set(SKIP_LOADER, true);

const ADMIN_URL = `${environment.apiBaseUrl}/api/admin`;

const pageParams = (cursor: string | null): HttpParams => {
  const params = new HttpParams().set('limit', PAGE_LIMIT);
  return cursor ? params.set('cursor', cursor) : params;
};

@Injectable({ providedIn: 'root' })
export class CustomersService {
  private readonly http = inject(HttpClient);

  list(search: string, cursor: string | null): Observable<CustomersPageDto> {
    const params = search ? pageParams(cursor).set('q', search) : pageParams(cursor);
    return this.http.get<CustomersPageDto>(`${ADMIN_URL}/customers`, { params, context: ownLoading() });
  }

  blocked(cursor: string | null): Observable<BlockedPageDto> {
    return this.http.get<BlockedPageDto>(`${ADMIN_URL}/blacklist`, { params: pageParams(cursor), context: ownLoading() });
  }

  /** The backend blocks by phone number and cancels the customer's future appointments. */
  block(request: BlockRequestDto): Observable<BlockedEntryDto> {
    return this.http.post<BlockedEntryDto>(`${ADMIN_URL}/blacklist`, request, { context: ownLoading() });
  }

  unblock(blockId: number): Observable<void> {
    return this.http.delete<void>(`${ADMIN_URL}/blacklist/${blockId}`, { context: ownLoading() });
  }

  /** Data removal on the customer's request: name, number and chats are erased, the appointment history stays. */
  anonymize(customerId: number): Observable<CustomerDto> {
    return this.http.post<CustomerDto>(`${ADMIN_URL}/customers/${customerId}/anonymize`, {}, { context: ownLoading() });
  }
}
