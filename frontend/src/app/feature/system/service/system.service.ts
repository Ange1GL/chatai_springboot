import { HttpClient, HttpContext, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { SKIP_LOADER } from '@/core/interceptor/loader.interceptor';
import {
  AI_USAGE_DAYS,
  AUDIT_PAGE_LIMIT,
  AiUsageDto,
  AuditKind,
  AuditPageDto,
  SystemHealthDto,
  TechnicalSettingsDto,
} from '../models/system.dto';

// Every section renders its own loading state.
const ownLoading = () => new HttpContext().set(SKIP_LOADER, true);

@Injectable({ providedIn: 'root' })
export class SystemService {
  private readonly http = inject(HttpClient);
  private readonly adminUrl = `${environment.apiBaseUrl}/api/admin`;

  health(): Observable<SystemHealthDto> {
    return this.http.get<SystemHealthDto>(`${this.adminUrl}/system/health`, { context: ownLoading() });
  }

  aiUsage(): Observable<AiUsageDto> {
    const params = new HttpParams().set('days', AI_USAGE_DAYS);
    return this.http.get<AiUsageDto>(`${this.adminUrl}/system/ai-usage`, { params, context: ownLoading() });
  }

  /** `filter` is an AuthEvent for the auth audit and a BlacklistAction for the blacklist audit; null lists everything. */
  audit(kind: AuditKind, filter: string | null, cursor: string | null): Observable<AuditPageDto> {
    let params = new HttpParams().set('limit', AUDIT_PAGE_LIMIT);
    if (filter) {
      params = params.set(kind === 'auth' ? 'event' : 'action', filter);
    }
    if (cursor) {
      params = params.set('cursor', cursor);
    }
    return this.http.get<AuditPageDto>(`${this.adminUrl}/system/audit/${kind}`, { params, context: ownLoading() });
  }

  technicalSettings(): Observable<TechnicalSettingsDto> {
    return this.http.get<TechnicalSettingsDto>(`${this.adminUrl}/settings`, { context: ownLoading() });
  }

  updateTechnicalSettings(request: Partial<TechnicalSettingsDto>): Observable<TechnicalSettingsDto> {
    return this.http.patch<TechnicalSettingsDto>(`${this.adminUrl}/settings/technical`, request, { context: ownLoading() });
  }
}
