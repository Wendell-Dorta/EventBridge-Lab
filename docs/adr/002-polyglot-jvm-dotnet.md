# ADR 002 — Interoperabilidade Poliglota JVM (Kotlin) + .NET 8 via Contrato JSON Versionado

- **Status:** Aceito
- **Data:** 2026-12-01

## Contexto
O projeto simula um ambiente corporativo heterogêneo onde o domínio de pedidos é mantido na stack JVM (`Kotlin + Spring Boot 3`) e o domínio de auditoria assíncrona é mantido em `C# / .NET 8`.

## Decisão
Desacoplar produtor e consumidor exclusivamente pelo broker RabbitMQ usando payloads JSON UTF-8 com contrato explícito (`schemaVersion: "1.0"`), datas em ISO-8601 UTC (`Instant` / `DateTimeOffset`), valores monetários com precisão decimal fixa (`BigDecimal` / `decimal`) e metadados de correlação (`traceId` + header `X-Correlation-Id`).

## Consequências
- **Positivas:** Independência total de deploy, banco de dados (`orders_db` vs `audit_db`) e linguagem. Qualquer serviço pode ser escalado ou substituído sem impactar o outro, desde que respeite o contrato de evento.
- **Negativas / Trade-offs:** Exige disciplina na evolução de schema (mudanças incompatíveis requerem incremento de `schemaVersion` ou novo `eventType`) e validação explícita de contrato no consumidor para rotear mensagens inválidas à DLQ.
