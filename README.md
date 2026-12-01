# EventBridge Lab

[![CI](https://github.com/Wendell-Dorta/EventBridge-Lab/actions/workflows/ci.yml/badge.svg)](https://github.com/Wendell-Dorta/EventBridge-Lab/actions/workflows/ci.yml)

Projeto de estudo focado na integração assíncrona entre dois ecossistemas diferentes: uma API em **Kotlin (Spring Boot 3)** e um worker em **C# (.NET 8)** trocando eventos pelo **RabbitMQ**.

A ideia central é evitar os problemas comuns de mensageria em produção: perder eventos se o broker cair depois do `COMMIT` no banco (*dual-write*) e processar mensagens repetidas mais de uma vez.

## Como funciona na prática

1. O cliente envia `POST /api/v1/orders` com um header `Idempotency-Key` para a API em Kotlin.
2. A API grava o pedido (`orders`) e o evento (`outbox_events`) na mesma transação do PostgreSQL.
3. Um job em background (`OutboxPublisher`) lê os eventos pendentes, envia para o RabbitMQ com `X-Correlation-Id` e marca como `PUBLISHED`.
4. O worker em .NET 8 consome a fila, valida o JSON e verifica pelo `EventId` se o evento já foi gravado em `audit_records` (idempotência).
5. Se chegar um payload quebrado ou ocorrer erro persistente após 3 tentativas, a mensagem vai para a Dead Letter Queue (`eventbridge.orders.audit.dlq`) e fica registrada em `dead_letter_records`.

## Arquitetura

```mermaid
flowchart LR
    Client["Cliente HTTP"] -->|"POST /api/v1/orders"| API["order-producer-kotlin<br/>(Spring Boot 3)"]

    subgraph OrdersDB["PostgreSQL (orders_db)"]
        Orders[(orders)]
        Outbox[(outbox_events)]
    end

    API -->|"Mesma transação"| Orders
    API -->|"Mesma transação"| Outbox

    Relay["OutboxPublisher"] -->|"Lê PENDING"| Outbox
    Relay -->|"Publica JSON"| Exchange["RabbitMQ<br/>eventbridge.orders.exchange"]

    Exchange --> Queue["eventbridge.orders.audit.queue"]
    Queue -->|"Consome + Retry (3x)"| Worker["audit-worker-dotnet<br/>(.NET 8 BackgroundService)"]

    Worker -->|"Erro permanente / contrato inválido"| DLQ["DLQ<br/>eventbridge.orders.audit.dlq"]
    Worker -->|"Grava se EventId inédito"| AuditDB[("PostgreSQL (audit_db)<br/>audit_records / dead_letter_records")]

    API -.->|"/actuator/prometheus"| Prom["Prometheus"]
    Worker -.->|"/metrics"| Prom
    Prom --> Grafana["Grafana"]
```

## Stack

- **Produtor:** Kotlin 1.9, Java 21, Spring Boot 3.4, Spring Data JPA, Flyway, Spring AMQP, Micrometer, SpringDoc OpenAPI.
- **Consumidor:** C#, .NET 8, `BackgroundService`, EF Core 8 (Npgsql), `RabbitMQ.Client`, Serilog, `prometheus-net`.
- **Infraestrutura:** PostgreSQL 16 (bancos separados `orders_db` e `audit_db`), RabbitMQ 3.13, Prometheus, Grafana e Docker Compose.
- **Testes e CI:** JUnit 5, Mockito-Kotlin, MockMvc + H2, xUnit, FluentAssertions, EF Core InMemory e GitHub Actions.

## Estrutura de pastas

```text
EventBridge-Lab/
├── .github/workflows/ci.yml
├── docker-compose.yml
├── order-producer-kotlin/     # API HTTP + Transactional Outbox
├── audit-worker-dotnet/       # Worker RabbitMQ + Idempotência + DLQ
├── infra/                     # Scripts de init do Postgres, Prometheus e Grafana
└── docs/                      # Documentação técnica, ADRs e roteiro de revisão
```

## Como rodar

### Com Docker Compose

```bash
docker compose up --build -d
```

Portas expostas:

| Serviço | Endereço | Observação |
| :--- | :--- | :--- |
| Order Producer (Swagger) | `http://localhost:8080/swagger-ui.html` | Métricas em `/actuator/prometheus` |
| Audit Worker | `http://localhost:8081/api/v1/audits` | Métricas em `/metrics` |
| RabbitMQ Management | `http://localhost:15672` | Login: `guest` / `guest` |
| Prometheus | `http://localhost:9090` | Coleta dos dois serviços |
| Grafana | `http://localhost:3000` | Login: `admin` / `admin` |

### Rodar os testes localmente (sem Docker)

Produtor Kotlin:
```bash
cd order-producer-kotlin
mvn test
```

Worker .NET 8:
```bash
cd audit-worker-dotnet
dotnet test
```

## Testando o fluxo via curl

Criar um pedido:
```bash
curl -i -X POST http://localhost:8080/api/v1/orders \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: pedido-001" \
  -d '{"customerId": "cliente-01", "amount": 249.90, "currency": "BRL"}'
```

Repetir com a mesma `Idempotency-Key` retorna `200 OK` com o mesmo pedido, sem duplicar registro ou evento:
```bash
curl -i -X POST http://localhost:8080/api/v1/orders \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: pedido-001" \
  -d '{"customerId": "cliente-01", "amount": 249.90, "currency": "BRL"}'
```

Conferir o status do Outbox e os registros auditados pelo worker .NET:
```bash
curl http://localhost:8080/api/v1/outbox/stats
curl http://localhost:8081/api/v1/audits
curl http://localhost:8081/api/v1/audits/dead-letters
```

## Documentação

- [Detalhes de arquitetura e garantias de entrega](./docs/architecture.md)
- [Guia de revisão técnica (perguntas e respostas)](./docs/interview-guide.md)
- [ADR 001 - Transactional Outbox](./docs/adr/001-transactional-outbox.md)
- [ADR 002 - Contrato JSON entre Kotlin e .NET](./docs/adr/002-polyglot-jvm-dotnet.md)
