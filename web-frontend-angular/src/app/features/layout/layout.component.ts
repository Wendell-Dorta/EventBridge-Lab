import { Component, computed, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { AuthService } from '../../core/services/auth.service';

@Component({
  selector: 'app-layout',
  standalone: true,
  imports: [CommonModule, RouterOutlet, RouterLink, RouterLinkActive],
  template: `
    <nav class="navbar navbar-expand-lg navbar-dark bg-dark">
      <div class="container">
        <a class="navbar-brand fw-bold" routerLink="/orders">EventBridge Lab</a>

        <div class="collapse navbar-collapse show">
          <ul class="navbar-nav me-auto mb-2 mb-lg-0">
            <li class="nav-item">
              <a class="nav-link" routerLink="/orders" routerLinkActive="active">Pedidos</a>
            </li>
            @if (canViewAudit()) {
              <li class="nav-item">
                <a class="nav-link" routerLink="/audit" routerLinkActive="active">Outbox & Auditoria (.NET)</a>
              </li>
              <li class="nav-item">
                <a class="nav-link" routerLink="/notifications" routerLinkActive="active">Notificações (Rails)</a>
              </li>
            }
            @if (isAdmin()) {
              <li class="nav-item">
                <a class="nav-link" routerLink="/security" routerLinkActive="active">Segurança & Admin</a>
              </li>
            }
          </ul>

          <div class="d-flex align-items-center gap-3 text-light">
            @if (user(); as u) {
              <span class="small">
                <strong>{{ u.username }}</strong>
                @for (role of u.roles; track role) {
                  <span class="badge bg-primary ms-1">{{ role }}</span>
                }
                <span class="badge bg-secondary ms-1">scope: {{ u.customerScope }}</span>
              </span>
            }
            <button type="button" class="btn btn-outline-light btn-sm" (click)="logout()">
              Sair
            </button>
          </div>
        </div>
      </div>
    </nav>

    <main class="container py-4">
      <router-outlet></router-outlet>
      <footer class="mt-4 pt-3 border-top text-muted small">
        EventBridge Lab — Kotlin + .NET 8 + Ruby on Rails + Angular • LGPD: mascaramento em logs, portabilidade e anonimização.
      </footer>
    </main>
  `
})
export class LayoutComponent {
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);

  readonly user = this.authService.user;
  readonly canViewAudit = computed(() => this.authService.hasRole('ADMIN', 'AUDITOR'));
  readonly isAdmin = computed(() => this.authService.hasRole('ADMIN'));

  logout(): void {
    this.authService.logout().subscribe(() => {
      this.router.navigate(['/login']);
    });
  }
}
