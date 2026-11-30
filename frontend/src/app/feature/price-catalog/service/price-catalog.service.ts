import { HttpClient, HttpContext } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { SKIP_LOADER } from '@/core/interceptor/loader.interceptor';
import { CreateServiceRequestDto, ServiceDto, UpdateServiceRequestDto } from '../models/price-catalog.dto';

// Every caller renders its own loading state (skeletons, button spinners).
const ownLoading = () => new HttpContext().set(SKIP_LOADER, true);

@Injectable({ providedIn: 'root' })
export class PriceCatalogService {
  private readonly http = inject(HttpClient);
  private readonly url = `${environment.apiBaseUrl}/api/admin/services`;

  list(): Observable<ServiceDto[]> {
    return this.http.get<ServiceDto[]>(this.url, { context: ownLoading() });
  }

  create(request: CreateServiceRequestDto): Observable<ServiceDto> {
    return this.http.post<ServiceDto>(this.url, request, { context: ownLoading() });
  }

  update(id: number, request: UpdateServiceRequestDto): Observable<ServiceDto> {
    return this.http.patch<ServiceDto>(`${this.url}/${id}`, request, { context: ownLoading() });
  }
}
