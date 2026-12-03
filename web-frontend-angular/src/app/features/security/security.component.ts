import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { OrderService } from '../../core/services/order.service';
import { SecurityEvent, UserSummary } from '../../core/models/api.models';

@Component({
  selector: 'app-security',
  standalone: true,
  imports: [CommonModule],
  template: `
    <div class="d-flex justify-content-between align-items-center mb-3">
      <h2 class="h5 fw-bold mb-0">Administração de Usuários & Auditoria de Segurança</h2>
      <button type="button" class="btn btn-outline-primary btn-sm" (click)="reloadAll()">Atualizar</button>
    </div>

    @if (feedback(); as msg) {
      <div class="alert alert-info py-2 small" role="alert">{{ msg }}</div>
    }

    <div class="card shadow-sm border-0 mb-4">
      <div class="card-header bg-white fw-semibold">Usuários Cadastrados</div>
      <div class="table-responsive">
        <table class="table table-sm table-hover mb-0 small align-middle">
          <thead class="table-light">
            <tr>
              <th>Usuário</th>
              <th>E-mail</th>
              <th>Roles</th>
              <th>Scope ABAC</th>
              <th>Status</th>
              <th>Ações</th>
            </tr>
          </thead>
          <tbody>
            @for (u of users(); track u.id) {
              <tr>
                <td class="fw-semibold">{{ u.username }}</td>
                <td>{{ u.email }}</td>
                <td>
                  @for (r of u.roles; track r) {
                    <span class="badge bg-primary me-1">{{ r }}</span>
                  }
                </td>
                <td><code>{{ u.customerScope }}</code></td>
                <td>
                  @if (u.lockedUntil) {
                    <span class="badge bg-danger">LOCKED</span>
                  } @else if (u.active) {
                    <span class="badge bg-success">ACTIVE</span>
                  } @else {
                    <span class="badge bg-secondary">DISABLED</span>
                  }
                </td>
                <td class="d-flex gap-1">
                  @if (u.lockedUntil || u.failedLoginAttempts > 0) {
                    <button type="button" class="btn btn-outline-warning btn-sm py-0" (click)="unlockUser(u.id)">
                      Desbloquear
                    </button>
                  }
                  <button type="button" class="btn btn-outline-secondary btn-sm py-0" (click)="toggleAuditor(u)">
                    {{ u.roles.includes('AUDITOR') ? 'Remover Auditor' : 'Tornar Auditor' }}
                  </button>
                  <button type="button" class="btn btn-outline-dark btn-sm py-0" (click)="toggleActive(u)">
                    {{ u.active ? 'Desativar' : 'Ativar' }}
                  </button>
                </td>
              </tr>
            }
          </tbody>
        </table>
      </div>
    </div>

    <div class="card shadow-sm border-0">
      <div class="card-header bg-white fw-semibold">Eventos de Auditoria de Segurança</div>
      <div class="table-responsive">
        <table class="table table-sm mb-0 small">
          <thead class="table-light">
            <tr>
              <th>Data</th>
              <th>Evento</th>
              <th>Actor</th>
              <th>Alvo</th>
              <th>IP</th>
              <th>Detalhes</th>
            </tr>
          </thead>
          <tbody>
            @for (evt of securityEvents(); track evt.id) {
              <tr>
                <td>{{ evt.createdAt | date: 'dd/MM HH:mm:ss' }}</td>
                <td><span class="badge bg-dark">{{ evt.eventType }}</span></td>
                <td>{{ evt.actor }}</td>
                <td><code>{{ evt.target }}</code></td>
                <td><code>{{ evt.ipAddress }}</code></td>
                <td>{{ evt.details || '-' }}</td>
              </tr>
            } @empty {
              <tr>
                <td colspan="6" class="text-center text-muted py-3">Nenhum evento registrado.</td>
              </tr>
            }
          </tbody>
        </table>
      </div>
    </div>
  `
})
export class SecurityComponent implements OnInit {
  private readonly orderService = inject(OrderService);

  readonly users = signal<UserSummary[]>([]);
  readonly securityEvents = signal<SecurityEvent[]>([]);
  readonly feedback = signal<string | null>(null);

  ngOnInit(): void {
    this.reloadAll();
  }

  reloadAll(): void {
    this.orderService.listUsers().subscribe({ next: (u) => this.users.set(u) });
    this.orderService.listSecurityEvents(0, 30).subscribe({
      next: (res) => this.securityEvents.set(res.items)
    });
  }

  unlockUser(id: string): void {
    this.orderService.updateUser(id, { unlock: true }).subscribe({
      next: () => {
        this.feedback.set('Conta desbloqueada.');
        this.reloadAll();
      }
    });
  }

  toggleAuditor(user: UserSummary): void {
    const roles = user.roles.includes('AUDITOR') ? ['OPERATOR'] : ['AUDITOR'];
    this.orderService.updateUser(user.id, { roles }).subscribe({
      next: () => {
        this.feedback.set(`Perfil de ${user.username} atualizado para ${roles.join(',')}.`);
        this.reloadAll();
      }
    });
  }

  toggleActive(user: UserSummary): void {
    this.orderService.updateUser(user.id, { active: !user.active }).subscribe({
      next: () => {
        this.feedback.set(`Status de ${user.username} atualizado.`);
        this.reloadAll();
      }
    });
  }
}
