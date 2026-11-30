import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, tap } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { AuthUserDto } from '@/core/model/auth-user.dto';
import { SessionService } from '@/core/service/session.service';
import { LoginRequestDto } from '../models/login-request.dto';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly session = inject(SessionService);

  login(request: LoginRequestDto): Observable<AuthUserDto> {
    return this.http
      .post<AuthUserDto>(`${environment.apiBaseUrl}/api/auth/login`, request)
      .pipe(tap((user) => this.session.setUser(user)));
  }
}
