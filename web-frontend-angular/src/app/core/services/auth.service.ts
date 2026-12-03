import { Injectable, computed, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, catchError, finalize, of, shareReplay, tap } from 'rxjs';
import { LoginPayload, RegisterPayload, UserProfile } from '../models/api.models';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);

  private readonly _user = signal<UserProfile | null>(null);
  private refreshInFlight$: Observable<UserProfile> | null = null;
  readonly user = this._user.asReadonly();
  readonly isAuthenticated = computed(() => this._user() !== null);

  initCsrf(): Observable<{ token: string }> {
    return this.http.get<{ token: string }>('/api/v1/auth/csrf', { withCredentials: true });
  }

  register(payload: RegisterPayload): Observable<UserProfile> {
    return this.http
      .post<UserProfile>('/api/v1/auth/register', payload, { withCredentials: true })
      .pipe(tap((profile) => this._user.set(profile)));
  }

  login(payload: LoginPayload): Observable<UserProfile> {
    return this.http
      .post<UserProfile>('/api/v1/auth/login', payload, { withCredentials: true })
      .pipe(tap((profile) => this._user.set(profile)));
  }

  refresh(): Observable<UserProfile> {
    if (!this.refreshInFlight$) {
      this.refreshInFlight$ = this.http
        .post<UserProfile>('/api/v1/auth/refresh', {}, { withCredentials: true })
        .pipe(
          tap((profile) => this._user.set(profile)),
          finalize(() => {
            this.refreshInFlight$ = null;
          }),
          shareReplay(1)
        );
    }
    return this.refreshInFlight$;
  }

  loadCurrentUser(): Observable<UserProfile | null> {
    return this.http
      .get<UserProfile>('/api/v1/auth/me', { withCredentials: true })
      .pipe(
        tap((profile) => this._user.set(profile)),
        catchError(() => {
          this._user.set(null);
          return of(null);
        })
      );
  }

  logout(): Observable<void> {
    return this.http
      .post<void>('/api/v1/auth/logout', {}, { withCredentials: true })
      .pipe(
        tap(() => this._user.set(null)),
        catchError(() => {
          this._user.set(null);
          return of(void 0);
        })
      );
  }

  clearSession(): void {
    this._user.set(null);
  }

  hasRole(...roles: string[]): boolean {
    const current = this._user();
    if (!current) return false;
    return roles.some((role) => current.roles.includes(role));
  }
}
