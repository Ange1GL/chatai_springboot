import { HttpClient, HttpContext, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { SKIP_LOADER } from '@/core/interceptor/loader.interceptor';
import { CreateUserRequestDto, USERS_PAGE_LIMIT, UpdateUserRequestDto, UserDto, UsersPageDto } from '../models/user.dto';

// Every caller renders its own loading state (skeletons, button spinners).
const ownLoading = () => new HttpContext().set(SKIP_LOADER, true);

@Injectable({ providedIn: 'root' })
export class UsersService {
  private readonly http = inject(HttpClient);
  private readonly url = `${environment.apiBaseUrl}/api/admin/users`;

  list(cursor: string | null): Observable<UsersPageDto> {
    const params = new HttpParams().set('limit', USERS_PAGE_LIMIT);
    return this.http.get<UsersPageDto>(this.url, { params: cursor ? params.set('cursor', cursor) : params, context: ownLoading() });
  }

  create(request: CreateUserRequestDto): Observable<UserDto> {
    return this.http.post<UserDto>(this.url, request, { context: ownLoading() });
  }

  update(id: number, request: UpdateUserRequestDto): Observable<UserDto> {
    return this.http.patch<UserDto>(`${this.url}/${id}`, request, { context: ownLoading() });
  }

  /** The user must pick a new password on their next sign-in. */
  resetPassword(id: number, temporaryPassword: string): Observable<void> {
    return this.http.post<void>(`${this.url}/${id}/reset-password`, { temporaryPassword }, { context: ownLoading() });
  }
}
