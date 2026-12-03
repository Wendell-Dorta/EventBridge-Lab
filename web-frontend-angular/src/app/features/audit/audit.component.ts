import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AuthService } from '../../core/services/auth.service';
import { OrderService } from '../../core/services/order.service';
import {
  AuditRecord,
  DeadLetterRecord,
  OutboxEventResponse,
  OutboxStats
} from '../../core/models/api.models';

@Component({
  selector: 'app-audit',
  standalone: true,
  imports: [CommonModule, FormsModule],
  template: `
    <div class="d-flex justify-content-between align-items-center mb-3">
      <h2 class="h5 fw-bold mb-0">Outbox (Kotlin) & Auditoria (.NET 8)</h2>
      <button type="button" class="btn btn-outline-primary btn-sm" (click)="reloadAll()">Atualizar</button>
    </div>

    @if (feedback(); as msg) {
      <div class="alert alert-info py-2 small" role="alert">{{ msg }}</div>
    }

    <div class="row g-3 mb-4">
      <div class="col-md-4">
        <div class="card border-0 shadow-sm text-center p-3">
          <div class="small text-muted">Outbox Pending</div>
          <div class="h4 fw-bold text-warning mb-0">{{ outboxStats().pending }}</div>
        </div>
      </div>
      <div class="col-md-4">
        <div class="card border-0 shadow-sm text-center p-3">
          <div class="small text-muted">Outbox Published</div>
          <div class="h4 fw-bold text-success mb-0">{{ outboxStats().published }}</div>
        </div>
      </div>
      <div class="col-md-4">
        <div class="card border-0 shadow-sm text-center p-3">
          <div class="small text-muted">Outbox Failed</div>
          <div class="h4 fw-bold text-danger mb-0">{{ outboxStats().failed }}</div>
        </div>
      </div>
    </div>

    <div class="row g-4">
      <div class="col-lg-8">
        <div class="card shadow-sm border-0 mb-4">
          <div class="card-header bg-white d-flex flex-wrap gap-2 justify-content-between align-items-center">
            <span class="fw-semibold">Registros Auditados (.NET 8 Worker — {{ auditTotal() }})</span>
            <div class="d-flex gap-2">
              <input
                type="text"
                class="form-control form-control-sm"
                style="width: 170px"
                placeholder="Buscar customer/trace"
                [(ngModel)]="auditSearch"
                (keyup.enter)="loadAudits(1)"
              />
              <select class="form-select form-select-sm" style="width: 150px" [(ngModel)]="eventTypeFilter" (change)="loadAudits(1)">
                <option value="">Todos eventos</option>
                <option value="order.created">order.created</option>
                <option value="order.cancelled">order.cancelled</option>
              </select>
            </div>
          </div>

          <div class="table-responsive">
            <table class="table table-sm table-hover mb-0 small">
              <thead class="table-light">
                <tr>
                  <th>Evento</th>
                  <th>Customer</th>
                  <th>Valor</th>
                  <th>Trace ID</th>
                  <th>Processado</th>
                </tr>
              </thead>
              <tbody>
                @for (audit of audits(); track audit.id) {
                  <tr>
                    <td>
                      <span [class]="audit.eventType === 'order.cancelled' ? 'badge bg-secondary' : 'badge bg-info text-dark'">
                        {{ audit.eventType }}
                      </span>
                    </td>
                    <td><code>{{ audit.customerId }}</code></td>
                    <td>{{ audit.amount | number: '1.2-2' }} {{ audit.currency }}</td>
                    <td>{{ audit.traceId }}</td>
                    <td>{{ audit.processedAt | date: 'dd/MM HH:mm:ss' }}</td>
                  </tr>
                } @empty {
                  <tr>
                    <td colspan="5" class="text-center text-muted py-3">Nenhum registro auditado ainda.</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        </div>

        @if (failedOutbox().length > 0) {
          <div class="card shadow-sm border-0">
            <div class="card-header bg-white fw-semibold text-danger">Eventos Outbox com Falha</div>
            <div class="table-responsive">
              <table class="table table-sm mb-0 small">
                <thead>
                  <tr>
                    <th>Tipo</th>
                    <th>Erro</th>
                    <th>Tentativas</th>
                    @if (isAdmin()) {
                      <th>Ação</th>
                    }
                  </tr>
                </thead>
                <tbody>
                  @for (evt of failedOutbox(); track evt.id) {
                    <tr>
                      <td><code>{{ evt.eventType }}</code></td>
                      <td>{{ evt.lastError }}</td>
                      <td>{{ evt.retryCount }}</td>
                      @if (isAdmin()) {
                        <td>
                          <button type="button" class="btn btn-outline-primary btn-sm py-0" (click)="retryOutbox(evt.id)">
                            Reprocessar
                          </button>
                        </td>
                      }
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          </div>
        }
      </div>

      <div class="col-lg-4">
        <div class="card shadow-sm border-0">
          <div class="card-header bg-white fw-semibold">Dead Letter Queue (DLQ)</div>
          <div class="card-body p-2 small">
            @for (dlq of deadLetters(); track dlq.id) {
              <div class="border rounded p-2 mb-2 bg-light">
                <div class="fw-semibold text-danger">{{ dlq.errorReason }}</div>
                <div class="text-muted mb-2">Trace: {{ dlq.traceId || 'n/a' }}</div>
                @if (isAdmin()) {
                  <button type="button" class="btn btn-outline-primary btn-sm py-0" (click)="reprocessDlq(dlq.id)">
                    Reprocessar DLQ
                  </button>
                }
              </div>
            } @empty {
              <p class="text-muted text-center my-3">Sem mensagens na DLQ.</p>
            }
          </div>
        </div>
      </div>
    </div>
  `
})
export class AuditComponent implements OnInit {
  private readonly authService = inject(AuthService);
  private readonly orderService = inject(OrderService);

  readonly isAdmin = computed(() => this.authService.hasRole('ADMIN'));
  readonly outboxStats = signal<OutboxStats>({ pending: 0, published: 0, failed: 0 });
  readonly failedOutbox = signal<OutboxEventResponse[]>([]);
  readonly audits = signal<AuditRecord[]>([]);
  readonly auditTotal = signal(0);
  readonly deadLetters = signal<DeadLetterRecord[]>([]);
  readonly feedback = signal<string | null>(null);

  auditSearch = '';
  eventTypeFilter = '';

  ngOnInit(): void {
    this.reloadAll();
  }

  reloadAll(): void {
    this.orderService.getOutboxStats().subscribe({
      next: (stats) => this.outboxStats.set(stats),
      error: () => void 0
    });
    this.orderService.listOutboxEvents('FAILED', 0, 20).subscribe({
      next: (res) => this.failedOutbox.set(res.items),
      error: () => void 0
    });
    this.loadAudits(1);
    this.orderService.listDeadLetters().subscribe({
      next: (dlq) => this.deadLetters.set(dlq),
      error: () => void 0
    });
  }

  loadAudits(page: number): void {
    this.orderService.listAudits(page, 15, this.eventTypeFilter, this.auditSearch).subscribe({
      next: (res) => {
        this.audits.set(res.items);
        this.auditTotal.set(res.totalCount);
      },
      error: () => void 0
    });
  }

  retryOutbox(id: string): void {
    this.orderService.retryOutboxEvent(id).subscribe({
      next: () => {
        this.feedback.set(`Evento ${id} recolocado em fila PENDING.`);
        this.reloadAll();
      }
    });
  }

  reprocessDlq(id: string): void {
    this.orderService.reprocessDeadLetter(id).subscribe({
      next: (res) => {
        this.feedback.set(`DLQ ${id} reprocessada (${res.outcome}).`);
        this.reloadAll();
      },
      error: (err) => this.feedback.set(err?.error?.detail || 'Payload inválido não pode ser reprocessado.')
    });
  }
}
