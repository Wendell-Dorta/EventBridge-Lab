import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpResponse } from '@angular/common/http';
import { of } from 'rxjs';
import { OrdersComponent } from './orders.component';
import { AuthService } from '../../core/services/auth.service';
import { OrderService } from '../../core/services/order.service';
import { UserProfile } from '../../core/models/api.models';

describe('OrdersComponent', () => {
  function setupWithUser(profile: UserProfile) {
    const userSignal = signal<UserProfile | null>(profile);
    const authMock = {
      user: userSignal.asReadonly(),
      hasRole: (...roles: string[]) => roles.some((r) => profile.roles.includes(r))
    };

    const orderMock = jasmine.createSpyObj<OrderService>('OrderService', [
      'listOrders',
      'createOrder',
      'cancelOrder',
      'anonymizeCustomer',
      'exportMyLgpdData'
    ]);
    orderMock.listOrders.and.returnValue(
      of({
        items: [
          {
            id: 'ord-1',
            customerId: 'cust-operator-01',
            amount: 199.9,
            currency: 'BRL',
            status: 'CREATED',
            idempotencyKey: 'k1',
            createdAt: '2026-12-03T18:00:00Z'
          }
        ],
        page: 0,
        size: 10,
        totalElements: 1,
        totalPages: 1
      })
    );
    orderMock.createOrder.and.returnValue(
      of(
        new HttpResponse({
          status: 201,
          body: {
            id: 'ord-2',
            customerId: 'cust-operator-01',
            amount: 199.9,
            currency: 'BRL',
            status: 'CREATED',
            idempotencyKey: 'k2',
            createdAt: '2026-12-03T18:00:00Z'
          }
        })
      )
    );
    orderMock.cancelOrder.and.returnValue(
      of({
        id: 'ord-1',
        customerId: 'cust-operator-01',
        amount: 199.9,
        currency: 'BRL',
        status: 'CANCELLED',
        idempotencyKey: 'k1',
        createdAt: '2026-12-03T18:00:00Z'
      })
    );

    TestBed.configureTestingModule({
      imports: [OrdersComponent],
      providers: [
        { provide: AuthService, useValue: authMock },
        { provide: OrderService, useValue: orderMock }
      ]
    });

    const fixture: ComponentFixture<OrdersComponent> = TestBed.createComponent(OrdersComponent);
    fixture.detectChanges();
    return { fixture, component: fixture.componentInstance, orderMock };
  }

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('should lock customerId to customerScope for OPERATOR', () => {
    const { component } = setupWithUser({
      username: 'operator',
      roles: ['OPERATOR'],
      customerScope: 'cust-operator-01'
    });

    expect(component.orderForm.controls.customerId.disabled).toBeTrue();
    expect(component.orderForm.controls.customerId.value).toBe('cust-operator-01');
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

  it('should call cancelOrder when cancelling an order', () => {
    const { component, orderMock } = setupWithUser({
      username: 'admin',
      roles: ['ADMIN'],
      customerScope: '*'
    });

    component.cancelOrder('ord-1');
    expect(orderMock.cancelOrder).toHaveBeenCalledWith('ord-1');
  });
});
