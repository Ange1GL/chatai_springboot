import { HttpClient, HttpContext, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { SKIP_LOADER } from '@/core/interceptor/loader.interceptor';
import { DayHoursDto } from '@/shared/models/schedule.dto';
import {
  BLOCKS_PAGE_LIMIT,
  CreatedTimeBlockDto,
  CreateTimeBlockRequestDto,
  ShopSettingsDto,
  TimeBlockPageDto,
  UpdateShopProfileRequestDto,
  UpsertHoursRequestDto,
} from '../models/settings.dto';

// Every caller renders its own loading state (skeletons, button spinners).
const ownLoading = () => new HttpContext().set(SKIP_LOADER, true);

const ADMIN_URL = `${environment.apiBaseUrl}/api/admin`;

@Injectable({ providedIn: 'root' })
export class SettingsService {
  private readonly http = inject(HttpClient);

  settings(): Observable<ShopSettingsDto> {
    return this.http.get<ShopSettingsDto>(`${ADMIN_URL}/settings`, { context: ownLoading() });
  }

  updateProfile(request: UpdateShopProfileRequestDto): Observable<ShopSettingsDto> {
    return this.http.patch<ShopSettingsDto>(`${ADMIN_URL}/settings/profile`, request, { context: ownLoading() });
  }

  hours(): Observable<DayHoursDto[]> {
    return this.http.get<DayHoursDto[]>(`${ADMIN_URL}/hours`, { context: ownLoading() });
  }

  /** 0 = Sunday .. 6 = Saturday. */
  setHours(weekday: number, request: UpsertHoursRequestDto): Observable<DayHoursDto> {
    return this.http.put<DayHoursDto>(`${ADMIN_URL}/hours/${weekday}`, request, { context: ownLoading() });
  }

  closeDay(weekday: number): Observable<void> {
    return this.http.delete<void>(`${ADMIN_URL}/hours/${weekday}`, { context: ownLoading() });
  }

  blocks(cursor: string | null): Observable<TimeBlockPageDto> {
    const params = new HttpParams().set('limit', BLOCKS_PAGE_LIMIT);
    return this.http.get<TimeBlockPageDto>(`${ADMIN_URL}/time-blocks`, {
      params: cursor ? params.set('cursor', cursor) : params,
      context: ownLoading(),
    });
  }

  createBlock(request: CreateTimeBlockRequestDto): Observable<CreatedTimeBlockDto> {
    return this.http.post<CreatedTimeBlockDto>(`${ADMIN_URL}/time-blocks`, request, { context: ownLoading() });
  }

  removeBlock(id: number): Observable<void> {
    return this.http.delete<void>(`${ADMIN_URL}/time-blocks/${id}`, { context: ownLoading() });
  }
}
