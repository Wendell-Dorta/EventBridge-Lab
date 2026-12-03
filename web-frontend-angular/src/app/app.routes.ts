import { Routes } from '@angular/router';
import { authGuard } from './core/guards/auth.guard';
import { roleGuard } from './core/guards/role.guard';
import { LoginComponent } from './features/login/login.component';
import { RegisterComponent } from './features/register/register.component';
import { LayoutComponent } from './features/layout/layout.component';
import { OrdersComponent } from './features/orders/orders.component';
import { AuditComponent } from './features/audit/audit.component';
import { NotificationsComponent } from './features/notifications/notifications.component';
import { SecurityComponent } from './features/security/security.component';

export const routes: Routes = [
  { path: 'login', component: LoginComponent },
  { path: 'register', component: RegisterComponent },
  {
    path: '',
    component: LayoutComponent,
    canActivate: [authGuard],
    children: [
      { path: 'orders', component: OrdersComponent },
      { path: 'audit', component: AuditComponent, canActivate: [roleGuard('ADMIN', 'AUDITOR')] },
      { path: 'notifications', component: NotificationsComponent, canActivate: [roleGuard('ADMIN', 'AUDITOR')] },
      { path: 'security', component: SecurityComponent, canActivate: [roleGuard('ADMIN')] },
      { path: '', redirectTo: 'orders', pathMatch: 'full' }
    ]
  },
  { path: '**', redirectTo: 'orders' }
];
