import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AuthService } from './auth.service';

describe('AuthService', () => {
  let service: AuthService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()]
    });
    service = TestBed.inject(AuthService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('should authenticate via /api/v1/auth/login with credentials and update user signal', () => {
    service.login({ username: 'admin', password: 'Admin@123' }).subscribe((profile) => {
      expect(profile.username).toBe('admin');
    });

    const req = httpMock.expectOne('/api/v1/auth/login');
    expect(req.request.method).toBe('POST');
    expect(req.request.withCredentials).toBeTrue();
    req.flush({ username: 'admin', roles: ['ADMIN'], customerScope: '*' });

    expect(service.isAuthenticated()).toBeTrue();
    expect(service.hasRole('ADMIN')).toBeTrue();
    expect(service.hasRole('OPERATOR')).toBeFalse();
  });

  it('should clear session on logout', () => {
    service.login({ username: 'auditor', password: 'Auditor@123' }).subscribe();
    httpMock.expectOne('/api/v1/auth/login').flush({
      username: 'auditor',
      roles: ['AUDITOR'],
      customerScope: '*'
    });

    service.logout().subscribe();
    const logoutReq = httpMock.expectOne('/api/v1/auth/logout');
    expect(logoutReq.request.method).toBe('POST');
    logoutReq.flush(null);

    expect(service.isAuthenticated()).toBeFalse();
    expect(service.user()).toBeNull();
  });

  it('should coalesce concurrent refresh calls into a single HTTP request (single-flight)', () => {
    let completed = 0;
    service.refresh().subscribe(() => completed++);
    service.refresh().subscribe(() => completed++);

    const refreshReqs = httpMock.match('/api/v1/auth/refresh');
    expect(refreshReqs.length).toBe(1);
    refreshReqs[0].flush({ username: 'admin', roles: ['ADMIN'], customerScope: '*' });

    expect(completed).toBe(2);
    expect(service.user()?.username).toBe('admin');
  });
});
