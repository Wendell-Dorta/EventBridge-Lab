export interface UserProfile {
  username: string;
  roles: string[];
  customerScope: string;
}

export interface LoginPayload {
  username: string;
  password: string;
}

export interface RegisterPayload {
  username: string;
  email: string;
  password: string;
  lgpdConsentAccepted: boolean;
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

export interface PageResponse<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface OutboxStats {
  pending: number;
  published: number;
  failed: number;
}

export interface OutboxEventResponse {
  id: string;
  aggregateId: string;
  eventType: string;
  status: 'PENDING' | 'PUBLISHED' | 'FAILED';
  retryCount: number;
  lastError: string | null;
  createdAt: string;
  publishedAt: string | null;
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

export interface AuditPagedResponse {
  items: AuditRecord[];
  page: number;
  pageSize: number;
  totalCount: number;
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

export interface MyLgpdDataResponse {
  username: string;
  email: string | null;
  roles: string[];
  customerScope: string;
  lgpdConsentAt: string | null;
  orders: OrderResponse[];
  exportedAt: string;
}

export interface UserSummary {
  id: string;
  username: string;
  email: string;
  roles: string[];
  customerScope: string;
  active: boolean;
  failedLoginAttempts: number;
  lockedUntil: string | null;
  lgpdConsentAt: string;
  createdAt: string;
}

export interface UpdateUserPayload {
  roles?: string[];
  active?: boolean;
  customerScope?: string;
  unlock?: boolean;
}

export interface SecurityEvent {
  id: string;
  eventType: string;
  actor: string;
  target: string;
  ipAddress: string;
  details: string | null;
  createdAt: string;
}

export interface WebhookEndpoint {
  id: string;
  name: string;
  targetUrl: string;
  maskedSecret: string;
  subscribedEvents: string;
  active: boolean;
  createdBy: string;
  createdAt: string;
}

export interface CreateWebhookPayload {
  name: string;
  targetUrl: string;
  secretHmac: string;
  subscribedEvents: string;
}

export interface NotificationDelivery {
  id: string;
  eventId: string;
  orderId: string;
  eventType: string;
  customerId: string;
  targetUrl: string;
  status: string;
  attempts: number;
  responseCode: number | null;
  errorMessage: string | null;
  deliveredAt: string | null;
}

export interface DeliveriesPagedResponse {
  items: NotificationDelivery[];
  page: number;
  pageSize: number;
  totalCount: number;
}
