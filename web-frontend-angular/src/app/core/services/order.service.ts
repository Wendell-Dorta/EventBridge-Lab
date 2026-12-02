import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpHeaders, HttpResponse } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  AnonymizationResponse,
  AuditRecord,
  CreateOrderPayload,
  DeadLetterRecord,
  OrderResponse,
  OutboxStats
} from '../models/api.models';

@Injectable({ providedIn: 'root' })
export class OrderService {
  private readonly http = inject(HttpClient);

  createOrder(payload: CreateOrderPayload, idempotencyKey: string): Observable<HttpResponse<OrderResponse>> {
    const headers = new HttpHeaders({ 'Idempotency-Key': idempotencyKey });
    return this.http.post<OrderResponse>('/api/v1/orders', payload, {
      headers,
      observe: 'response',
      withCredentials: true
    });
  }

  listOrders(): Observable<OrderResponse[]> {
    return this.http.get<OrderResponse[]>('/api/v1/orders', { withCredentials: true });
  }

  getOutboxStats(): Observable<OutboxStats> {
    return this.http.get<OutboxStats>('/api/v1/outbox/stats', { withCredentials: true });
  }

  listAudits(): Observable<AuditRecord[]> {
    return this.http.get<AuditRecord[]>('/api/v1/audits', { withCredentials: true });
  }

  listDeadLetters(): Observable<DeadLetterRecord[]> {
    return this.http.get<DeadLetterRecord[]>('/api/v1/audits/dead-letters', { withCredentials: true });
  }

  anonymizeCustomer(customerId: string): Observable<AnonymizationResponse> {
    return this.http.delete<AnonymizationResponse>(
      `/api/v1/privacy/customers/${encodeURIComponent(customerId)}`,
      { withCredentials: true }
    );
  }
}
