import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormsModule, ReactiveFormsModule, Validators } from '@angular/forms';
import { AuthService } from '../../core/services/auth.service';
import { OrderService } from '../../core/services/order.service';
import { OrderResponse } from '../../core/models/api.models';

@Component({
  selector: 'app-orders',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, FormsModule],
  template: `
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

    <div class="d-flex justify-content-between align-items-center mb-3">
      <h2 class="h5 fw-bold mb-0">Pedidos & Transactional Outbox</h2>
      <button type="button" class="btn btn-outline-secondary btn-sm" (click)="exportMyData()">
        Exportar Meus Dados (LGPD JSON)
      </button>
    </div>

    <div class="row g-4">
      @if (canCreateOrders()) {
        <div class="col-lg-4">
          <div class="card shadow-sm border-0">
            <div class="card-header bg-white fw-semibold">Novo Pedido</div>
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
                    <input id="idempotencyKey" type="text" class="form-control" formControlName="idempotencyKey" />
                    <button type="button" class="btn btn-outline-secondary" (click)="regenerateKey()">
                      Nova chave
                    </button>
                  </div>
                </div>

                <button type="submit" class="btn btn-primary btn-sm w-100" [disabled]="submitting()">
                  {{ submitting() ? 'Enviando...' : 'Enviar Pedido' }}
                </button>
              </form>
            </div>
          </div>
        </div>
      }

      <div [class]="canCreateOrders() ? 'col-lg-8' : 'col-12'">
        <div class="card shadow-sm border-0">
          <div class="card-header bg-white d-flex flex-wrap gap-2 justify-content-between align-items-center">
            <span class="fw-semibold">Lista de Pedidos ({{ totalElements() }})</span>
            <div class="d-flex gap-2">
              <input
                type="text"
                class="form-control form-control-sm"
                style="width: 180px"
                placeholder="Buscar customer ou key"
                [(ngModel)]="searchTerm"
                (keyup.enter)="loadOrders(0)"
              />
              <select
                class="form-select form-select-sm"
                style="width: 130px"
                [(ngModel)]="statusFilter"
                (change)="loadOrders(0)"
              >
                <option value="">Todos status</option>
                <option value="CREATED">CREATED</option>
                <option value="CANCELLED">CANCELLED</option>
              </select>
              <button type="button" class="btn btn-outline-primary btn-sm" (click)="loadOrders(page())">
                Filtrar
              </button>
            </div>
          </div>

          <div class="table-responsive">
            <table class="table table-sm table-hover mb-0 small align-middle">
              <thead class="table-light">
                <tr>
                  <th>Customer</th>
                  <th>Valor</th>
                  <th>Idempotency Key</th>
                  <th>Status</th>
                  <th>Ações</th>
                </tr>
              </thead>
              <tbody>
                @for (order of orders(); track order.id) {
                  <tr>
                    <td><code>{{ order.customerId }}</code></td>
                    <td>{{ order.amount | number: '1.2-2' }} {{ order.currency }}</td>
                    <td class="text-truncate" style="max-width: 150px">{{ order.idempotencyKey }}</td>
                    <td>
                      <span [class]="order.status === 'CANCELLED' ? 'badge bg-secondary' : 'badge bg-success'">
                        {{ order.status }}
                      </span>
                    </td>
                    <td class="d-flex gap-1">
                      @if (canCreateOrders() && order.status === 'CREATED') {
                        <button
                          type="button"
                          class="btn btn-outline-warning btn-sm py-0 px-2"
                          (click)="cancelOrder(order.id)"
                        >
                          Cancelar
                        </button>
                      }
                      @if (isAdmin() && !order.customerId.startsWith('ANON-')) {
                        <button
                          type="button"
                          class="btn btn-outline-danger btn-sm py-0 px-2"
                          (click)="anonymize(order.customerId)"
                        >
                          Anonimizar
                        </button>
                      }
                    </td>
                  </tr>
                } @empty {
                  <tr>
                    <td colspan="5" class="text-center text-muted py-3">Nenhum pedido encontrado.</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>

          @if (totalPages() > 1) {
            <div class="card-footer bg-white d-flex justify-content-between align-items-center small">
              <span>Página {{ page() + 1 }} de {{ totalPages() }}</span>
              <div class="btn-group btn-group-sm">
                <button
                  type="button"
                  class="btn btn-outline-secondary"
                  [disabled]="page() === 0"
                  (click)="loadOrders(page() - 1)"
                >
                  Anterior
                </button>
                <button
                  type="button"
                  class="btn btn-outline-secondary"
                  [disabled]="page() + 1 >= totalPages()"
                  (click)="loadOrders(page() + 1)"
                >
                  Próxima
                </button>
              </div>
            </div>
          }
        </div>
      </div>
    </div>
  `
})
export class OrdersComponent implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly authService = inject(AuthService);
  private readonly orderService = inject(OrderService);

  readonly user = this.authService.user;
  readonly canCreateOrders = computed(() => this.authService.hasRole('ADMIN', 'OPERATOR'));
  readonly isAdmin = computed(() => this.authService.hasRole('ADMIN'));

  readonly orders = signal<OrderResponse[]>([]);
  readonly page = signal(0);
  readonly totalPages = signal(0);
  readonly totalElements = signal(0);
  readonly submitting = signal(false);
  readonly feedback = signal<string | null>(null);
  readonly errorBanner = signal<string | null>(null);

  searchTerm = '';
  statusFilter = '';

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
    this.loadOrders(0);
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
          this.feedback.set(
            resp.status === 201
              ? `Pedido ${resp.body?.id} criado com sucesso (201 Created).`
              : `Requisição idempotente reutilizou pedido ${resp.body?.id} (200 OK).`
          );
          this.loadOrders(0);
        },
        error: (err) => {
          this.submitting.set(false);
          this.errorBanner.set(err?.error?.detail || 'Falha ao enviar pedido.');
        }
      });
  }

  cancelOrder(id: string): void {
    this.orderService.cancelOrder(id).subscribe({
      next: () => {
        this.feedback.set(`Pedido ${id} cancelado e evento order.cancelled enviado ao Outbox.`);
        this.loadOrders(this.page());
      },
      error: (err) => this.errorBanner.set(err?.error?.detail || 'Erro ao cancelar pedido.')
    });
  }

  anonymize(customerId: string): void {
    this.orderService.anonymizeCustomer(customerId).subscribe({
      next: (res) => {
        this.feedback.set(
          `LGPD: ${res.anonymizedRecords} pedido(s) anonimizado(s) para ${res.anonymizedIdentifier}.`
        );
        this.loadOrders(this.page());
      },
      error: (err) => this.errorBanner.set(err?.error?.detail || 'Erro ao anonimizar registros.')
    });
  }

  exportMyData(): void {
    this.orderService.exportMyLgpdData().subscribe({
      next: (data) => {
        const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' });
        const url = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = url;
        link.download = `lgpd-export-${data.username}.json`;
        link.click();
        URL.revokeObjectURL(url);
        this.feedback.set('Exportação LGPD concluída com sucesso.');
      },
      error: (err) => this.errorBanner.set(err?.error?.detail || 'Erro ao exportar dados LGPD.')
    });
  }

  loadOrders(targetPage: number): void {
    this.orderService.listOrders(targetPage, 10, this.statusFilter, this.searchTerm).subscribe({
      next: (res) => {
        this.orders.set(res.items);
        this.page.set(res.page);
        this.totalPages.set(res.totalPages);
        this.totalElements.set(res.totalElements);
      },
      error: (err) => this.errorBanner.set(err?.error?.detail || 'Erro ao carregar pedidos.')
    });
  }

  private buildKey(): string {
    return `order-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
  }
}
