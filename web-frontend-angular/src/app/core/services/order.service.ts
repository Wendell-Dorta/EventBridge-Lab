import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpHeaders, HttpParams, HttpResponse } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  AnonymizationResponse,
  AuditPagedResponse,
  CreateOrderPayload,
  CreateWebhookPayload,
  DeadLetterRecord,
  DeliveriesPagedResponse,
  MyLgpdDataResponse,
  OrderResponse,
  OutboxEventResponse,
  OutboxStats,
  PageResponse,
  SecurityEvent,
  UpdateUserPayload,
  UserSummary,
  WebhookEndpoint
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

  cancelOrder(id: string): Observable<OrderResponse> {
    return this.http.post<OrderResponse>(`/api/v1/orders/${encodeURIComponent(id)}/cancel`, {}, { withCredentials: true });
  }

  listOrders(page = 0, size = 10, status = '', search = ''): Observable<PageResponse<OrderResponse>> {
    let params = new HttpParams().set('page', page).set('size', size);
    if (status) params = params.set('status', status);
    if (search.trim()) params = params.set('search', search.trim());
    return this.http.get<PageResponse<OrderResponse>>('/api/v1/orders', { params, withCredentials: true });
  }

  getOutboxStats(): Observable<OutboxStats> {
    return this.http.get<OutboxStats>('/api/v1/outbox/stats', { withCredentials: true });
  }

  listOutboxEvents(status = '', page = 0, size = 10): Observable<PageResponse<OutboxEventResponse>> {
    let params = new HttpParams().set('page', page).set('size', size);
    if (status) params = params.set('status', status);
    return this.http.get<PageResponse<OutboxEventResponse>>('/api/v1/outbox/events', { params, withCredentials: true });
  }

  retryOutboxEvent(id: string): Observable<OutboxEventResponse> {
    return this.http.post<OutboxEventResponse>(
      `/api/v1/outbox/${encodeURIComponent(id)}/retry`,
      {},
      { withCredentials: true }
    );
  }

  listAudits(page = 1, pageSize = 10, eventType = '', search = ''): Observable<AuditPagedResponse> {
    let params = new HttpParams().set('page', page).set('pageSize', pageSize);
    if (eventType) params = params.set('eventType', eventType);
    if (search.trim()) params = params.set('search', search.trim());
    return this.http.get<AuditPagedResponse>('/api/v1/audits', { params, withCredentials: true });
  }

  listDeadLetters(): Observable<DeadLetterRecord[]> {
    return this.http.get<DeadLetterRecord[]>('/api/v1/audits/dead-letters', { withCredentials: true });
  }

  reprocessDeadLetter(id: string): Observable<{ reprocessed: boolean; outcome?: string }> {
    return this.http.post<{ reprocessed: boolean; outcome?: string }>(
      `/api/v1/audits/dead-letters/${encodeURIComponent(id)}/reprocess`,
      {},
      { withCredentials: true }
    );
  }

  exportMyLgpdData(): Observable<MyLgpdDataResponse> {
    return this.http.get<MyLgpdDataResponse>('/api/v1/privacy/my-data', { withCredentials: true });
  }

  anonymizeCustomer(customerId: string): Observable<AnonymizationResponse> {
    return this.http.delete<AnonymizationResponse>(
      `/api/v1/privacy/customers/${encodeURIComponent(customerId)}`,
      { withCredentials: true }
    );
  }

  listUsers(): Observable<UserSummary[]> {
    return this.http.get<UserSummary[]>('/api/v1/admin/users', { withCredentials: true });
  }

  updateUser(id: string, payload: UpdateUserPayload): Observable<UserSummary> {
    return this.http.patch<UserSummary>(
      `/api/v1/admin/users/${encodeURIComponent(id)}`,
      payload,
      { withCredentials: true }
    );
  }

  listSecurityEvents(page = 0, size = 20): Observable<PageResponse<SecurityEvent>> {
    const params = new HttpParams().set('page', page).set('size', size);
    return this.http.get<PageResponse<SecurityEvent>>('/api/v1/admin/security-events', {
      params,
      withCredentials: true
    });
  }

  listWebhooks(): Observable<WebhookEndpoint[]> {
    return this.http.get<WebhookEndpoint[]>('/api/v1/notifications/webhooks', { withCredentials: true });
  }

  createWebhook(payload: CreateWebhookPayload): Observable<WebhookEndpoint> {
    return this.http.post<WebhookEndpoint>('/api/v1/notifications/webhooks', payload, { withCredentials: true });
  }

  deleteWebhook(id: string): Observable<void> {
    return this.http.delete<void>(`/api/v1/notifications/webhooks/${encodeURIComponent(id)}`, {
      withCredentials: true
    });
  }

  listDeliveries(page = 1, pageSize = 15): Observable<DeliveriesPagedResponse> {
    const params = new HttpParams().set('page', page).set('pageSize', pageSize);
    return this.http.get<DeliveriesPagedResponse>('/api/v1/notifications/deliveries', {
      params,
      withCredentials: true
    });
  }
}
