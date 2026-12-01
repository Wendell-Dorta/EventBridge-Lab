# Arquitetura Detalhada — EventBridge Lab

Este documento explica os mecanismos de confiabilidade implementados entre o produtor **Kotlin/Spring Boot 3** e o consumidor **C#/.NET 8**.

---

## 1. O Problema do Dual-Write e o Transactional Outbox

Quando uma API recebe uma requisição `POST /api/v1/orders`, ela precisa realizar duas operações em sistemas distintos:
1. Gravar o pedido no banco de dados relacional (`PostgreSQL`).
2. Notificar serviços downstream via broker (`RabbitMQ`).

Sem o padrão **Transactional Outbox**, qualquer falha entre o `COMMIT` do banco e o `basicPublish` do broker gera **inconsistência definitiva** (o pedido existe no banco, mas o worker de auditoria nunca fica sabendo). Se você inverter a ordem (publicar antes de commitar) e o commit falhar, o worker processa um pedido fantasma.

### Como foi implementado no `order-producer-kotlin`
- Na classe `OrderService.createOrder`, `OrderRepository.save(order)` e `OutboxEventRepository.save(outboxEvent)` rodam dentro do mesmo método anotado com `@Transactional`.
- Se ocorrer qualquer erro no banco, **nenhum dos dois é persistido**.
- O `OutboxPublisher` roda em segundo plano (`@Scheduled`), busca registros `PENDING` em lotes ordenados por `createdAt`, envia para a exchange `eventbridge.orders.exchange` e atualiza o status para `PUBLISHED`.
- Caso o RabbitMQ esteja indisponível, o evento continua seguro no banco (`PENDING`), o contador `retryCount` é incrementado e o `lastError` é gravado. Ao atingir `maxRetries` (padrão `5`), o evento transiciona para `FAILED` para intervenção/reprocessamento manual, evitando loop infinito bloqueante.

---

## 2. Contrato Poliglota Versionado (JVM ↔ .NET)

A comunicação entre serviços de linguagens diferentes exige um contrato explícito e independente de recursos específicos de uma linguagem (nunca usar serialização binária acoplada à JVM ou ao .NET).

Formato JSON emitido pelo Kotlin e consumido pelo .NET (`schemaVersion: "1.0"`):

```json
{
  "eventId": "d9b6f938-3f9b-4d42-9c88-18a8f41c9210",
  "schemaVersion": "1.0",
  "eventType": "order.created",
  "occurredAt": "2026-12-01T18:30:00Z",
  "orderId": "8f1d4567-e89b-12d3-a456-426614174000",
  "customerId": "cliente-wendell-01",
  "amount": 249.90,
  "currency": "BRL",
  "traceId": "pedido-checkout-001"
}
```

### Cuidados de interoperabilidade aplicados
- **Datas em ISO-8601 UTC (`Instant` -> `DateTimeOffset`)**: evita incompatibilidade com timestamps numéricos.
- **Valores monetários (`BigDecimal` -> `decimal`)**: precisão exata de 2 casas decimais (`NUMERIC(15, 2)`), nunca `float`/`double`.
- **Nomenclatura explícita (`[JsonPropertyName("...")]` no C#)**: garante mapeamento determinístico mesmo com convenções diferentes (PascalCase no C# vs camelCase no JSON).
- **Correlação distribuída**: o `traceId` viaja tanto no corpo do evento quanto no header AMQP `X-Correlation-Id`.

---

## 3. Idempotência em Duas Camadas

### Camada 1 — Produtor HTTP (`Idempotency-Key`)
O cliente envia o header `Idempotency-Key`. A coluna `orders.idempotency_key` possui índice único (`ux_orders_idempotency_key`). Se o cliente repetir a chamada por timeout de rede, a API retorna `200 OK` com o pedido já salvo sem gerar um segundo `OutboxEvent`.

### Camada 2 — Consumidor RabbitMQ (`EventId`)
Em sistemas distribuídos com entrega *At-Least-Once*, o broker pode entregar a mesma mensagem mais de uma vez (por exemplo, se o worker processou e caiu antes de enviar o `BasicAck`).

No `OrderEventProcessor`:
1. Antes de gravar em `audit_records`, o worker verifica `AnyAsync(x => x.EventId == evt.EventId)`.
2. A tabela `audit_records` também possui índice único em `EventId` como rede de proteção contra concorrência.
3. Mensagens repetidas incrementam `eventbridge_worker_events_duplicated_total`, recebem `BasicAck` para sair da fila e **não alteram o estado de auditoria**.

---

## 4. Retry e Dead Letter Queue (DLQ)

O `RabbitMqConsumerService` distingue dois tipos de falha:

1. **Falha de Contrato (`InvalidEventContractException`)**: JSON malformado, `amount <= 0`, `eventId` vazio ou moeda inválida. Como tentar de novo nunca vai consertar um payload inválido, o worker registra em `dead_letter_records` e envia `BasicNack(..., requeue: false)` imediatamente, roteando a mensagem para a DLQ (`eventbridge.orders.audit.dlq`) via `eventbridge.orders.dlx`.
2. **Falha Transitória** (ex: queda momentânea do banco de auditoria): realiza até `MaxRetryAttempts` (3 tentativas com backoff crescente). Se esgotar as tentativas, persiste em `dead_letter_records` (quando possível) e envia para a DLQ (`requeue: false`), evitando o efeito *poison pill* que travaria a fila principal.

---

## 5. Observabilidade e Métricas Prometheus

| Serviço | Endpoint | Principais Métricas |
| :--- | :--- | :--- |
| **order-producer-kotlin** | `/actuator/prometheus` | `eventbridge_orders_created_total`, `eventbridge_outbox_published_total`, `eventbridge_outbox_failed_total` |
| **audit-worker-dotnet** | `/metrics` | `eventbridge_worker_events_processed_total`, `eventbridge_worker_events_duplicated_total`, `eventbridge_worker_events_dlq_total`, `eventbridge_worker_processing_duration_seconds` |
