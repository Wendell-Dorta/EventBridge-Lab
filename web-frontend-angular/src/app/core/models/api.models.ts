export interface UserProfile {
  username: string;
  roles: string[];
  customerScope: string;
}

export interface LoginPayload {
  username: string;
  password: string;
}

export interface CreateOrderPayload {
  customerId: string;
  amount: number;
  currency: string;
}

export interface OrderResponse {
  id: string;
  customerId: string;
  amount: number;
  currency: string;
  status: string;
  idempotencyKey: string;
  createdAt: string;
}

export interface OutboxStats {
  pending: number;
  published: number;
  failed: number;
}

export interface AuditRecord {
  id: string;
  eventId: string;
  orderId: string;
  customerId: string;
  amount: number;
  currency: string;
  eventType: string;
  traceId: string;
  occurredAt: string;
  processedAt: string;
}

export interface DeadLetterRecord {
  id: string;
  rawPayload: string;
  errorReason: string;
  traceId?: string;
  failedAt: string;
}

export interface AnonymizationResponse {
  anonymizedRecords: number;
  anonymizedIdentifier: string;
}
