import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { NotificationsComponent } from './notifications.component';
import { AuthService } from '../../core/services/auth.service';
import { OrderService } from '../../core/services/order.service';

describe('NotificationsComponent', () => {
  let fixture: ComponentFixture<NotificationsComponent>;
  let component: NotificationsComponent;
  let orderMock: jasmine.SpyObj<OrderService>;

  beforeEach(async () => {
    const userSignal = signal({ username: 'admin', roles: ['ADMIN'], customerScope: '*' });
    const authMock = {
      user: userSignal.asReadonly(),
      hasRole: (...roles: string[]) => roles.includes('ADMIN')
    };

    orderMock = jasmine.createSpyObj<OrderService>('OrderService', [
      'listWebhooks',
      'createWebhook',
      'deleteWebhook',
      'listDeliveries'
    ]);
    orderMock.listWebhooks.and.returnValue(of([]));
    orderMock.listDeliveries.and.returnValue(of({ items: [], page: 1, pageSize: 20, totalCount: 0 }));

    await TestBed.configureTestingModule({
      imports: [NotificationsComponent],
      providers: [
        { provide: AuthService, useValue: authMock },
        { provide: OrderService, useValue: orderMock }
      ]
    }).compileComponents();

    fixture = TestBed.createComponent(NotificationsComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should require https:// URL when creating a webhook', () => {
    component.webhookForm.setValue({
      name: 'Insecure Hook',
      targetUrl: 'http://hooks.example.com/events',
      secretHmac: 'strong-hmac-secret-1234',
      subscribedEvents: 'order.created'
    });
    component.createWebhook();

    expect(component.webhookForm.controls.targetUrl.invalid).toBeTrue();
    expect(orderMock.createWebhook).not.toHaveBeenCalled();
  });
});
