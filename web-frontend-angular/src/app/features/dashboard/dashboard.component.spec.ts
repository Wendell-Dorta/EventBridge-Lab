import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { HttpResponse } from '@angular/common/http';
import { of } from 'rxjs';
import { DashboardComponent } from './dashboard.component';
import { AuthService } from '../../core/services/auth.service';
import { OrderService } from '../../core/services/order.service';
import { UserProfile } from '../../core/models/api.models';

describe('DashboardComponent', () => {
  function setupWithUser(profile: UserProfile) {
    const userSignal = signal<UserProfile | null>(profile);
    const authMock = {
      user: userSignal.asReadonly(),
      hasRole: (...roles: string[]) => roles.some((r) => profile.roles.includes(r)),
      logout: jasmine.createSpy('logout').and.returnValue(of(void 0))
    };

    const orderMock = jasmine.createSpyObj<OrderService>('OrderService', [
      'listOrders',
      'getOutboxStats',
      'listAudits',
      'listDeadLetters',
      'createOrder',
      'anonymizeCustomer'
    ]);
    orderMock.listOrders.and.returnValue(of([]));
    orderMock.getOutboxStats.and.returnValue(of({ pending: 0, published: 2, failed: 0 }));
    orderMock.listAudits.and.returnValue(of([]));
    orderMock.listDeadLetters.and.returnValue(of([]));
    orderMock.createOrder.and.returnValue(
      of(
        new HttpResponse({
          status: 201,
          body: {
            id: 'ord-1',
            customerId: profile.customerScope === '*' ? 'cust-1' : profile.customerScope,
            amount: 199.9,
            currency: 'BRL',
            status: 'CREATED',
            idempotencyKey: 'k1',
            createdAt: '2026-12-02T20:00:00Z'
          }
        })
      )
    );

    TestBed.configureTestingModule({
      imports: [DashboardComponent],
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: authMock },
        { provide: OrderService, useValue: orderMock }
      ]
    });

    const fixture: ComponentFixture<DashboardComponent> = TestBed.createComponent(DashboardComponent);
    fixture.detectChanges();
    return { fixture, component: fixture.componentInstance, orderMock };
  }

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('should render audit and outbox sections for ADMIN', () => {
    const { fixture, orderMock } = setupWithUser({
      username: 'admin',
      roles: ['ADMIN'],
      customerScope: '*'
    });

    expect(orderMock.getOutboxStats).toHaveBeenCalled();
    expect(orderMock.listAudits).toHaveBeenCalled();
    expect(fixture.nativeElement.textContent).toContain('Outbox Published');
    expect(fixture.nativeElement.textContent).toContain('Auditoria Consumida');
  });

  it('should lock customerId to customerScope and hide audit panels for OPERATOR', () => {
    const { fixture, component, orderMock } = setupWithUser({
      username: 'operator',
      roles: ['OPERATOR'],
      customerScope: 'cust-operator-01'
    });

    expect(component.orderForm.controls.customerId.disabled).toBeTrue();
    expect(component.orderForm.controls.customerId.value).toBe('cust-operator-01');
    expect(orderMock.getOutboxStats).not.toHaveBeenCalled();
    expect(orderMock.listAudits).not.toHaveBeenCalled();
    expect(fixture.nativeElement.textContent).not.toContain('Auditoria Consumida');
  });

  it('should reject XSS characters in customerId on form validation', () => {
    const { component, orderMock } = setupWithUser({
      username: 'admin',
      roles: ['ADMIN'],
      customerScope: '*'
    });

    component.orderForm.controls.customerId.setValue('<script>alert(1)</script>');
    component.submitOrder();

    expect(component.orderForm.controls.customerId.invalid).toBeTrue();
    expect(orderMock.createOrder).not.toHaveBeenCalled();
  });
});
