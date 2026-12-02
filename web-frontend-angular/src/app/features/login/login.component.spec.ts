import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { LoginComponent } from './login.component';
import { AuthService } from '../../core/services/auth.service';

describe('LoginComponent', () => {
  let fixture: ComponentFixture<LoginComponent>;
  let component: LoginComponent;
  let authServiceSpy: jasmine.SpyObj<AuthService>;
  let router: Router;

  beforeEach(async () => {
    authServiceSpy = jasmine.createSpyObj<AuthService>('AuthService', ['initCsrf', 'login']);
    authServiceSpy.initCsrf.and.returnValue(of({ token: 'xsrf-123' }));

    await TestBed.configureTestingModule({
      imports: [LoginComponent],
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: authServiceSpy }
      ]
    }).compileComponents();

    router = TestBed.inject(Router);
    spyOn(router, 'navigate').and.resolveTo(true);

    fixture = TestBed.createComponent(LoginComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should mark form invalid when fields are empty', () => {
    component.submit();
    expect(component.form.invalid).toBeTrue();
    expect(authServiceSpy.login).not.toHaveBeenCalled();
  });

  it('should fill demo account credentials and navigate to /dashboard on successful login', () => {
    authServiceSpy.login.and.returnValue(
      of({ username: 'admin', roles: ['ADMIN'], customerScope: '*' })
    );

    component.fillDemo(component.demoAccounts[0]);
    component.submit();

    expect(authServiceSpy.login).toHaveBeenCalledWith({
      username: 'admin',
      password: 'Admin@123'
    });
    expect(router.navigate).toHaveBeenCalledWith(['/dashboard']);
  });

  it('should show error banner when login fails', () => {
    authServiceSpy.login.and.returnValue(
      throwError(() => ({ error: { detail: 'Invalid username or password' } }))
    );

    component.form.setValue({ username: 'admin', password: 'WrongPassword' });
    component.submit();
    fixture.detectChanges();

    expect(component.errorMessage()).toBe('Invalid username or password');
    const alert = fixture.nativeElement.querySelector('.alert-danger');
    expect(alert?.textContent).toContain('Invalid username or password');
  });
});
