import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { AuthService } from '../../core/services/auth.service';
import { OrderService } from '../../core/services/order.service';
import { NotificationDelivery, WebhookEndpoint } from '../../core/models/api.models';

@Component({
  selector: 'app-notifications',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule],
  template: `
    <div class="d-flex justify-content-between align-items-center mb-3">
      <h2 class="h5 fw-bold mb-0">Notificações & Webhooks (Ruby on Rails)</h2>
      <button type="button" class="btn btn-outline-primary btn-sm" (click)="reloadAll()">Atualizar</button>
    </div>

    @if (feedback(); as msg) {
      <div class="alert alert-info py-2 small" role="alert">{{ msg }}</div>
    }
    @if (errorBanner(); as err) {
      <div class="alert alert-danger py-2 small" role="alert">{{ err }}</div>
    }

    <div class="row g-4">
      @if (isAdmin()) {
        <div class="col-lg-4">
          <div class="card shadow-sm border-0">
            <div class="card-header bg-white fw-semibold">Cadastrar Webhook (HTTPS + SSRF Guard)</div>
            <div class="card-body">
              <form [formGroup]="webhookForm" (ngSubmit)="createWebhook()" novalidate>
                <div class="mb-3">
                  <label for="wh-name" class="form-label small fw-semibold">Nome</label>
                  <input id="wh-name" type="text" class="form-control form-control-sm" formControlName="name" />
                </div>

                <div class="mb-3">
                  <label for="wh-url" class="form-label small fw-semibold">Target URL (somente HTTPS público)</label>
                  <input
                    id="wh-url"
                    type="url"
                    class="form-control form-control-sm"
                    placeholder="https://hooks.example.com/events"
                    formControlName="targetUrl"
                    [class.is-invalid]="webhookForm.controls.targetUrl.touched && webhookForm.controls.targetUrl.invalid"
                  />
                  <div class="invalid-feedback">Informe uma URL HTTPS válida (IPs internos são bloqueados).</div>
                </div>

                <div class="mb-3">
                  <label for="wh-secret" class="form-label small fw-semibold">Secret HMAC-SHA256 (16+ chars)</label>
                  <input id="wh-secret" type="password" class="form-control form-control-sm" formControlName="secretHmac" />
                </div>

                <div class="mb-3">
                  <label for="wh-events" class="form-label small fw-semibold">Eventos inscritos</label>
                  <input id="wh-events" type="text" class="form-control form-control-sm" formControlName="subscribedEvents" />
                </div>

                <button type="submit" class="btn btn-primary btn-sm w-100">Salvar Webhook</button>
              </form>
            </div>
          </div>
        </div>
      }

      <div [class]="isAdmin() ? 'col-lg-8' : 'col-12'">
        <div class="card shadow-sm border-0 mb-4">
          <div class="card-header bg-white fw-semibold">Webhooks Configurados</div>
          <div class="table-responsive">
            <table class="table table-sm mb-0 small align-middle">
              <thead class="table-light">
                <tr>
                  <th>Nome</th>
                  <th>URL</th>
                  <th>Eventos</th>
                  <th>Segredo</th>
                  @if (isAdmin()) {
                    <th>Ação</th>
                  }
                </tr>
              </thead>
              <tbody>
                @for (wh of webhooks(); track wh.id) {
                  <tr>
                    <td class="fw-semibold">{{ wh.name }}</td>
                    <td><code>{{ wh.targetUrl }}</code></td>
                    <td>{{ wh.subscribedEvents }}</td>
                    <td><code>{{ wh.maskedSecret }}</code></td>
                    @if (isAdmin()) {
                      <td>
                        <button type="button" class="btn btn-outline-danger btn-sm py-0" (click)="deleteWebhook(wh.id)">
                          Remover
                        </button>
                      </td>
                    }
                  </tr>
                } @empty {
                  <tr>
                    <td colspan="5" class="text-center text-muted py-3">
                      Nenhum webhook externo cadastrado (eventos registrados no canal interno).
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        </div>

        <div class="card shadow-sm border-0">
          <div class="card-header bg-white fw-semibold">Histórico de Entregas ({{ deliveriesTotal() }})</div>
          <div class="table-responsive">
            <table class="table table-sm table-hover mb-0 small">
              <thead class="table-light">
                <tr>
                  <th>Evento</th>
                  <th>Customer</th>
                  <th>Destino</th>
                  <th>Status</th>
                  <th>HTTP</th>
                </tr>
              </thead>
              <tbody>
                @for (d of deliveries(); track d.id) {
                  <tr>
                    <td><span class="badge bg-info text-dark">{{ d.eventType }}</span></td>
                    <td><code>{{ d.customerId }}</code></td>
                    <td class="text-truncate" style="max-width: 180px"><code>{{ d.targetUrl }}</code></td>
                    <td>
                      <span [class]="d.status === 'DELIVERED' ? 'badge bg-success' : 'badge bg-danger'">
                        {{ d.status }}
                      </span>
                    </td>
                    <td>{{ d.responseCode ?? '-' }}</td>
                  </tr>
                } @empty {
                  <tr>
                    <td colspan="5" class="text-center text-muted py-3">Nenhuma entrega registrada ainda.</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        </div>
      </div>
    </div>
  `
})
export class NotificationsComponent implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly authService = inject(AuthService);
  private readonly orderService = inject(OrderService);

  readonly isAdmin = computed(() => this.authService.hasRole('ADMIN'));
  readonly webhooks = signal<WebhookEndpoint[]>([]);
  readonly deliveries = signal<NotificationDelivery[]>([]);
  readonly deliveriesTotal = signal(0);
  readonly feedback = signal<string | null>(null);
  readonly errorBanner = signal<string | null>(null);

  readonly webhookForm = this.fb.nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(80)]],
    targetUrl: ['', [Validators.required, Validators.pattern(/^https:\/\/.+/)]],
    secretHmac: ['', [Validators.required, Validators.minLength(16)]],
    subscribedEvents: ['order.created,order.cancelled', [Validators.required]]
  });

  ngOnInit(): void {
    this.reloadAll();
  }

  reloadAll(): void {
    this.orderService.listWebhooks().subscribe({
      next: (list) => this.webhooks.set(list),
      error: () => void 0
    });
    this.orderService.listDeliveries(1, 20).subscribe({
      next: (res) => {
        this.deliveries.set(res.items);
        this.deliveriesTotal.set(res.totalCount);
      },
      error: () => void 0
    });
  }

  createWebhook(): void {
    if (this.webhookForm.invalid) {
      this.webhookForm.markAllAsTouched();
      return;
    }

    this.errorBanner.set(null);
    this.orderService.createWebhook(this.webhookForm.getRawValue()).subscribe({
      next: () => {
        this.feedback.set('Webhook cadastrado com validação anti-SSRF e assinatura HMAC-SHA256.');
        this.webhookForm.reset({ subscribedEvents: 'order.created,order.cancelled' });
        this.reloadAll();
      },
      error: (err) => this.errorBanner.set(err?.error?.detail || 'URL rejeitada pela política de segurança.')
    });
  }

  deleteWebhook(id: string): void {
    this.orderService.deleteWebhook(id).subscribe({
      next: () => {
        this.feedback.set('Webhook removido.');
        this.reloadAll();
      }
    });
  }
}
