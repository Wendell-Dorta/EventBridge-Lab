import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { AuthService } from '../../core/services/auth.service';
import { OrderService } from '../../core/services/order.service';
import {
  AuditRecord,
  DeadLetterRecord,
  OrderResponse,
  OutboxStats
} from '../../core/models/api.models';

@Component({
  selector: 'app-dashboard',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule],
  template: `
    <nav class="navbar navbar-expand-lg navbar-dark bg-dark">
      <div class="container">
        <span class="navbar-brand fw-bold">EventBridge Lab</span>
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
    </nav>

    <main class="container py-4">
      @if (feedback(); as msg) {
        <div class="alert alert-info alert-dismissible fade show py-2 small" role="alert">
          {{ msg }}
          <button type="button" class="btn-close btn-sm" (click)="feedback.set(null)"></button>
        </div>
      }

      @if (errorBanner(); as err) {
        <div class="alert alert-danger py-2 small" role="alert">
          {{ err }}
        </div>
      }

      <div class="row g-4">
        @if (canCreateOrders()) {
          <div class="col-lg-5">
            <div class="card shadow-sm border-0">
              <div class="card-header bg-white fw-semibold">Criar Pedido (Transactional Outbox)</div>
              <div class="card-body">
                <form [formGroup]="orderForm" (ngSubmit)="submitOrder()" novalidate>
                  <div class="mb-3">
                    <label for="customerId" class="form-label small fw-semibold">Customer ID</label>
                    <input
                      id="customerId"
                      type="text"
                      class="form-control form-control-sm"
                      formControlName="customerId"
                      [class.is-invalid]="orderForm.controls.customerId.touched && orderForm.controls.customerId.invalid"
                    />
                    <div class="invalid-feedback">
                      Use 3 a 100 caracteres alfanuméricos, ponto, traço ou sublinhado.
                    </div>
                  </div>

                  <div class="row g-2 mb-3">
                    <div class="col-8">
                      <label for="amount" class="form-label small fw-semibold">Valor</label>
                      <input
                        id="amount"
                        type="number"
                        step="0.01"
                        class="form-control form-control-sm"
                        formControlName="amount"
                        [class.is-invalid]="orderForm.controls.amount.touched && orderForm.controls.amount.invalid"
                      />
                    </div>
                    <div class="col-4">
                      <label for="currency" class="form-label small fw-semibold">Moeda</label>
                      <select id="currency" class="form-select form-select-sm" formControlName="currency">
                        <option value="BRL">BRL</option>
                        <option value="USD">USD</option>
                        <option value="EUR">EUR</option>
                      </select>
                    </div>
                  </div>

                  <div class="mb-3">
                    <label for="idempotencyKey" class="form-label small fw-semibold">Idempotency-Key</label>
                    <div class="input-group input-group-sm">
                      <input
                        id="idempotencyKey"
                        type="text"
                        class="form-control"
                        formControlName="idempotencyKey"
                      />
                      <button type="button" class="btn btn-outline-secondary" (click)="regenerateKey()">
                        Nova chave
                      </button>
                    </div>
                  </div>

                  <div class="d-grid gap-2">
                    <button type="submit" class="btn btn-primary btn-sm" [disabled]="submitting()">
                      {{ submitting() ? 'Enviando...' : 'Enviar Pedido' }}
                    </button>
                  </div>
                </form>
              </div>
            </div>
          </div>
        }

        <div [class]="canCreateOrders() ? 'col-lg-7' : 'col-12'">
          @if (canViewAudit()) {
            <div class="row g-3 mb-3">
              <div class="col-4">
                <div class="card border-0 shadow-sm text-center p-3">
                  <div class="small text-muted">Outbox Pending</div>
                  <div class="h4 fw-bold text-warning mb-0">{{ outboxStats().pending }}</div>
                </div>
              </div>
              <div class="col-4">
                <div class="card border-0 shadow-sm text-center p-3">
                  <div class="small text-muted">Outbox Published</div>
                  <div class="h4 fw-bold text-success mb-0">{{ outboxStats().published }}</div>
                </div>
              </div>
              <div class="col-4">
                <div class="card border-0 shadow-sm text-center p-3">
                  <div class="small text-muted">Outbox Failed</div>
                  <div class="h4 fw-bold text-danger mb-0">{{ outboxStats().failed }}</div>
                </div>
              </div>
            </div>
          }

          <div class="card shadow-sm border-0">
            <div class="card-header bg-white d-flex justify-content-between align-items-center">
              <span class="fw-semibold">Pedidos (Producer Kotlin)</span>
              <button type="button" class="btn btn-outline-primary btn-sm" (click)="reloadAll()">
                Atualizar
              </button>
            </div>
            <div class="table-responsive">
              <table class="table table-sm table-hover mb-0 small">
                <thead class="table-light">
                  <tr>
                    <th>Customer</th>
                    <th>Valor</th>
                    <th>Idempotency Key</th>
                    <th>Status</th>
                    @if (isAdmin()) {
                      <th>LGPD</th>
                    }
                  </tr>
                </thead>
                <tbody>
                  @for (order of orders(); track order.id) {
                    <tr>
                      <td><code>{{ order.customerId }}</code></td>
                      <td>{{ order.amount | number: '1.2-2' }} {{ order.currency }}</td>
                      <td class="text-truncate" style="max-width: 160px">{{ order.idempotencyKey }}</td>
                      <td><span class="badge bg-success">{{ order.status }}</span></td>
                      @if (isAdmin()) {
                        <td>
                          @if (!order.customerId.startsWith('ANON-')) {
                            <button
                              type="button"
                              class="btn btn-outline-danger btn-sm py-0 px-2"
                              (click)="anonymize(order.customerId)"
                            >
                              Anonimizar
                            </button>
                          } @else {
                            <span class="text-muted">Anonimizado</span>
                          }
                        </td>
                      }
                    </tr>
                  } @empty {
                    <tr>
                      <td colspan="5" class="text-center text-muted py-3">Nenhum pedido encontrado.</td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          </div>
        </div>
      </div>

      @if (canViewAudit()) {
        <div class="row g-4 mt-1">
          <div class="col-lg-8">
            <div class="card shadow-sm border-0">
              <div class="card-header bg-white fw-semibold">
                Auditoria Consumida (Worker .NET 8 via RabbitMQ)
              </div>
              <div class="table-responsive">
                <table class="table table-sm table-hover mb-0 small">
                  <thead class="table-light">
                    <tr>
                      <th>Customer</th>
                      <th>Valor</th>
                      <th>Trace ID</th>
                      <th>Processado em</th>
                    </tr>
                  </thead>
                  <tbody>
                    @for (audit of audits(); track audit.id) {
                      <tr>
                        <td><code>{{ audit.customerId }}</code></td>
                        <td>{{ audit.amount | number: '1.2-2' }} {{ audit.currency }}</td>
                        <td>{{ audit.traceId }}</td>
                        <td>{{ audit.processedAt | date: 'dd/MM HH:mm:ss' }}</td>
                      </tr>
                    } @empty {
                      <tr>
                        <td colspan="4" class="text-center text-muted py-3">Nenhum registro auditado ainda.</td>
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
            </div>
          </div>

          <div class="col-lg-4">
            <div class="card shadow-sm border-0">
              <div class="card-header bg-white fw-semibold">Dead Letter Queue (DLQ)</div>
              <div class="card-body p-2 small">
                @for (dlq of deadLetters(); track dlq.id) {
                  <div class="border rounded p-2 mb-2 bg-light">
                    <div class="fw-semibold text-danger">{{ dlq.errorReason }}</div>
                    <div class="text-muted">Trace: {{ dlq.traceId || 'n/a' }}</div>
                  </div>
                } @empty {
                  <p class="text-muted text-center my-3">Sem mensagens na DLQ.</p>
                }
              </div>
            </div>
          </div>
        </div>
      }

      <footer class="mt-4 pt-3 border-top text-muted small">
        Privacidade & LGPD: os dados são processados apenas para demonstração de fluxo de pedidos, com mascaramento em logs e anonimização disponível para administradores.
      </footer>
    </main>
  `
})
export class DashboardComponent implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly authService = inject(AuthService);
  private readonly orderService = inject(OrderService);
  private readonly router = inject(Router);

  readonly user = this.authService.user;
  readonly canCreateOrders = computed(() => this.authService.hasRole('ADMIN', 'OPERATOR'));
  readonly canViewAudit = computed(() => this.authService.hasRole('ADMIN', 'AUDITOR'));
  readonly isAdmin = computed(() => this.authService.hasRole('ADMIN'));

  readonly orders = signal<OrderResponse[]>([]);
  readonly outboxStats = signal<OutboxStats>({ pending: 0, published: 0, failed: 0 });
  readonly audits = signal<AuditRecord[]>([]);
  readonly deadLetters = signal<DeadLetterRecord[]>([]);
  readonly submitting = signal(false);
  readonly feedback = signal<string | null>(null);
  readonly errorBanner = signal<string | null>(null);

  readonly orderForm = this.fb.nonNullable.group({
    customerId: [
      'cust-operator-01',
      [Validators.required, Validators.minLength(3), Validators.maxLength(100), Validators.pattern(/^[a-zA-Z0-9._-]+$/)]
    ],
    amount: [199.9, [Validators.required, Validators.min(0.01)]],
    currency: ['BRL', [Validators.required]],
    idempotencyKey: [this.buildKey(), [Validators.required]]
  });

  ngOnInit(): void {
    const current = this.user();
    if (current && !this.isAdmin() && current.customerScope !== '*') {
      this.orderForm.controls.customerId.setValue(current.customerScope);
      this.orderForm.controls.customerId.disable();
    }
    this.reloadAll();
  }

  regenerateKey(): void {
    this.orderForm.controls.idempotencyKey.setValue(this.buildKey());
  }

  submitOrder(): void {
    if (this.orderForm.invalid) {
      this.orderForm.markAllAsTouched();
      return;
    }

    this.submitting.set(true);
    this.errorBanner.set(null);

    const raw = this.orderForm.getRawValue();
    this.orderService
      .createOrder(
        {
          customerId: raw.customerId,
          amount: Number(raw.amount),
          currency: raw.currency
        },
        raw.idempotencyKey
      )
      .subscribe({
        next: (resp) => {
          this.submitting.set(false);
          const msg =
            resp.status === 201
              ? `Pedido ${resp.body?.id} criado com sucesso (201 Created).`
              : `Requisição idempotente reutilizou pedido ${resp.body?.id} (200 OK).`;
          this.feedback.set(msg);
          this.reloadAll();
        },
        error: (err) => {
          this.submitting.set(false);
          this.errorBanner.set(err?.error?.detail || 'Falha ao enviar pedido.');
        }
      });
  }

  anonymize(customerId: string): void {
    this.orderService.anonymizeCustomer(customerId).subscribe({
      next: (res) => {
        this.feedback.set(
          `LGPD: ${res.anonymizedRecords} pedido(s) anonimizado(s) para ${res.anonymizedIdentifier}.`
        );
        this.reloadAll();
      },
      error: (err) => {
        this.errorBanner.set(err?.error?.detail || 'Erro ao anonimizar registros.');
      }
    });
  }

  reloadAll(): void {
    this.orderService.listOrders().subscribe({
      next: (data) => this.orders.set(data),
      error: (err) => this.errorBanner.set(err?.error?.detail || 'Erro ao carregar pedidos.')
    });

    if (this.canViewAudit()) {
      this.orderService.getOutboxStats().subscribe({
        next: (stats) => this.outboxStats.set(stats),
        error: () => void 0
      });
      this.orderService.listAudits().subscribe({
        next: (list) => this.audits.set(list),
        error: () => void 0
      });
      this.orderService.listDeadLetters().subscribe({
        next: (dlq) => this.deadLetters.set(dlq),
        error: () => void 0
      });
    }
  }

  logout(): void {
    this.authService.logout().subscribe(() => {
      this.router.navigate(['/login']);
    });
  }

  private buildKey(): string {
    return `order-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
  }
}
