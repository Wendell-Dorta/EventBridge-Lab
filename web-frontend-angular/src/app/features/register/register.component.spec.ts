import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of } from 'rxjs';
import { RegisterComponent } from './register.component';
import { AuthService } from '../../core/services/auth.service';

describe('RegisterComponent', () => {
  let fixture: ComponentFixture<RegisterComponent>;
  let component: RegisterComponent;
  let authServiceSpy: jasmine.SpyObj<AuthService>;
  let router: Router;

  beforeEach(async () => {
    authServiceSpy = jasmine.createSpyObj<AuthService>('AuthService', ['initCsrf', 'register']);
    authServiceSpy.initCsrf.and.returnValue(of({ token: 'xsrf-123' }));

    await TestBed.configureTestingModule({
      imports: [RegisterComponent],
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: authServiceSpy }
      ]
    }).compileComponents();

    router = TestBed.inject(Router);
    spyOn(router, 'navigate').and.resolveTo(true);

    fixture = TestBed.createComponent(RegisterComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should reject weak passwords and unchecked LGPD consent', () => {
    component.form.setValue({
      username: 'wendell',
      email: 'wendell@example.com',
      password: '123',
      lgpdConsentAccepted: false
    });
    component.submit();

    expect(component.form.controls.password.invalid).toBeTrue();
    expect(component.form.controls.lgpdConsentAccepted.invalid).toBeTrue();
    expect(authServiceSpy.register).not.toHaveBeenCalled();
  });

  it('should submit valid registration with strong password and LGPD consent', () => {
    authServiceSpy.register.and.returnValue(
      of({ username: 'wendell', roles: ['OPERATOR'], customerScope: 'cust-wendell' })
    );

    component.form.setValue({
      username: 'wendell',
      email: 'wendell@example.com',
      password: 'Strong@Pass123',
      lgpdConsentAccepted: true
    });
    component.submit();

    expect(authServiceSpy.register).toHaveBeenCalled();
    expect(router.navigate).toHaveBeenCalledWith(['/orders']);
  });
});
