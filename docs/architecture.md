# Arquitetura Detalhada — EventBridge Lab

Este documento explica os fluxos entre o frontend Angular, o produtor Kotlin/Spring Boot 3, o worker de auditoria em C#/.NET 8 e o serviço de notificações em Ruby on Rails 7.2.

## 1. Transactional Outbox e Ciclo de Vida de Pedidos

A API Kotlin (`order-producer-kotlin`) grava alterações de estado na tabela `orders` (`CREATED` ou `CANCELLED`) e o respectivo evento (`order.created` ou `order.cancelled`) na tabela `outbox_events` dentro da mesma transação ACID no PostgreSQL (`orders_db`).

O `OutboxPublisher` lê eventos `PENDING` periodicamente e publica na `TopicExchange` `eventbridge.orders.exchange` usando o próprio `eventType` como *routing key*. Em caso de erro no broker, incrementa `retryCount` até o limite (5) antes de marcar `FAILED`, permitindo reprocessamento manual por administradores via `POST /api/v1/outbox/{id}/retry`.

## 2. Fan-out RabbitMQ para .NET 8 e Ruby on Rails

A exchange `eventbridge.orders.exchange` distribui mensagens via wildcard `order.#` para **duas filas independentes e duráveis**:
- `eventbridge.orders.audit.queue` → consumida pelo **worker .NET 8 (`audit-worker-dotnet`)**, que grava auditoria em `audit_db`.
- `eventbridge.orders.notifications.queue` → consumida pelo **worker Ruby on Rails (`notifications-consumer-rails`)**, que grava entregas e dispara webhooks HTTPS assinados com HMAC-SHA256 em `notifications_db`.

Ambas as filas possuem configuração `x-dead-letter-exchange: eventbridge.orders.dlx` para isolar *poison messages* em suas respectivas DLQs. O painel permite que administradores reprocessam registros da DLQ do `.NET 8` via `POST /api/v1/audits/dead-letters/{id}/reprocess`.

## 3. Contrato Poliglota Versionado (Kotlin ↔ .NET ↔ Rails)

```json
{
  "eventId": "d9b6f938-3f9b-4d42-9c88-18a8f41c9210",
  "schemaVersion": "1.0",
  "eventType": "order.created",
  "occurredAt": "2026-12-03T18:30:00Z",
  "orderId": "8f1d4567-e89b-12d3-a456-426614174000",
  "customerId": "cust-op1",
  "amount": 249.90,
  "currency": "BRL",
  "traceId": "pedido-001"
}
```

## 4. Idempotência em Todas as Camadas

- **HTTP (`Idempotency-Key`):** Evita criação duplicada de pedidos em retentativas de rede.
- **Worker .NET (`EventId`):** Índice único em `audit_records.EventId` impede auditoria duplicada.
- **Worker Rails (`event_id` + `target_url`):** Índice único em `notification_deliveries` impede disparo duplicado de webhook para o mesmo evento.
