import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, tap } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { AuthResponseDto, AuthUserDto } from '@/core/model/auth-user.dto';
import { SessionService } from '@/core/service/session.service';
import { ChangePasswordRequestDto } from '../models/change-password-request.dto';
import { LoginRequestDto } from '../models/login-request.dto';

const AUTH_URL = `${environment.apiBaseUrl}/api/auth`;

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly session = inject(SessionService);

  /** The cookies are set by the backend; the body only carries the user. */
  login(request: LoginRequestDto): Observable<AuthResponseDto> {
    return this.http.post<AuthResponseDto>(`${AUTH_URL}/login`, request).pipe(tap((response) => this.session.setUser(response.user)));
  }

  /** Revokes every login of the user and opens a new one (new cookies); the user no longer has to change the password. */
  changePassword(request: ChangePasswordRequestDto): Observable<AuthResponseDto> {
    return this.http
      .post<AuthResponseDto>(`${AUTH_URL}/change-password`, request)
      .pipe(tap((response) => this.session.setUser(response.user)));
  }

  /** The profile of the signed-in user, used to restore the session. */
  me(): Observable<AuthUserDto> {
    return this.http.get<AuthUserDto>(`${AUTH_URL}/me`);
  }
}
