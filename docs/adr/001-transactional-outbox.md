# ADR 001 — Adoção do Padrão Transactional Outbox

- **Status:** Aceito
- **Data:** 2026-12-01

## Contexto
O serviço `order-producer-kotlin` precisa persistir novos pedidos no PostgreSQL e emitir um evento `order.created` no RabbitMQ. Executar essas duas ações sequencialmente sem coordenação transacional cria risco de *dual-write* (pedido salvo sem evento publicado, ou evento publicado para transação que sofreu rollback).

## Decisão
Adotar o padrão **Transactional Outbox** com tabela dedicada `outbox_events` no banco `orders_db`:
1. `OrderService` persiste `Order` e `OutboxEvent` na mesma transação `@Transactional`.
2. `OutboxPublisher` consulta periodicamente eventos `PENDING`, publica no RabbitMQ e marca como `PUBLISHED` (ou `FAILED` após `maxRetries`).

## Consequências
- **Positivas:** Garantia forte de entrega *at-least-once* sem usar transações distribuídas 2PC/XA (que degradam performance e não são suportadas pelo RabbitMQ).
- **Negativas / Trade-offs:** Pequena latência eventual entre a gravação do pedido e a publicação na fila (até `poll-interval-ms`, configurado em 2s), além da exigência de consumidor idempotente no lado .NET.
