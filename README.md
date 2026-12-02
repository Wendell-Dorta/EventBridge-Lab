# EventBridge Lab

[![CI](https://github.com/Wendell-Dorta/EventBridge-Lab/actions/workflows/ci.yml/badge.svg)](https://github.com/Wendell-Dorta/EventBridge-Lab/actions/workflows/ci.yml)

Projeto de estudo focado na integração assíncrona entre um front-end em **Angular + Bootstrap + TypeScript**, uma API em **Kotlin (Spring Boot 3)** e um worker em **C# (.NET 8)** trocando eventos pelo **RabbitMQ**, protegidos por um proxy reverso **Nginx (HTTPS/WAF)**.

A ideia central é resolver problemas reais de produção: evitar perda de eventos após o `COMMIT` no banco (*Transactional Outbox*), impedir processamento duplicado (idempotência no HTTP e no consumidor) e aplicar práticas completas de segurança web (JWT em cookie `HttpOnly`, rotação de refresh token, CSRF, CORS restritivo, RBAC + ABAC, CSP, Rate Limit e LGPD).

## Arquitetura

```mermaid
flowchart LR
    Browser["Angular 19 + Bootstrap 5"] -->|"HTTPS + X-XSRF-TOKEN + Cookies HttpOnly"| Proxy["Nginx Reverse Proxy<br/>TLS + HSTS + CSP + WAF + Rate Limit"]

    Proxy -->|"/api/v1/orders, /auth, /privacy"| API["order-producer-kotlin<br/>(Spring Boot 3 + Spring Security)"]
    Proxy -->|"/api/v1/audits"| Worker["audit-worker-dotnet<br/>(.NET 8 + JWT Auth)"]
    Proxy -->|"/"| Browser

    API -->|"Mesma transação ACID"| OrdersDB[("PostgreSQL (orders_db)<br/>orders, outbox_events, refresh_tokens")]
    API -->|"OutboxPublisher"| Rabbit["RabbitMQ<br/>TopicExchange + DLX/DLQ"]
    Rabbit -->|"Consome + Retry (3x)"| Worker
    Worker -->|"Idempotência por EventId"| AuditDB[("PostgreSQL (audit_db)<br/>audit_records, dead_letter_records")]
```

## Stack

- **Front-end:** Angular 19 (Standalone), Bootstrap 5, TypeScript, Jasmine & Karma.
- **Produtor:** Kotlin 1.9, Java 21, Spring Boot 3.4, Spring Security, JJWT, Spring Data JPA, Flyway, Spring AMQP, Micrometer.
- **Consumidor:** C#, .NET 8, `BackgroundService`, JwtBearer Auth, EF Core 8 (Npgsql), `RabbitMQ.Client`, Serilog, `prometheus-net`.
- **Gateway & Infra:** Nginx (TLS autoassinado dev, HSTS, CSP, WAF, Rate Limit), PostgreSQL 16, RabbitMQ 3.13, Prometheus, Grafana e Docker Compose.

## Estrutura de pastas

```text
EventBridge-Lab/
├── .github/workflows/ci.yml     # CI: Kotlin, .NET 8, Angular (Jasmine/Karma) e Docker E2E
├── docker-compose.yml
├── web-frontend-angular/        # Interface Angular + Bootstrap + testes Jasmine/Karma
├── order-producer-kotlin/       # API HTTP + Security + Transactional Outbox
├── audit-worker-dotnet/         # Worker RabbitMQ + JWT Auth + Idempotência + DLQ
├── infra/                       # Nginx (HTTPS/WAF), init Postgres, Prometheus e Grafana
└── docs/                        # Arquitetura, segurança, ADRs e guia de revisão
```

## Como rodar

### Com Docker Compose

```bash
docker compose up --build -d
```

Acesse **`https://localhost`** no navegador (aceite o alerta do certificado autoassinado de desenvolvimento local).

Contas de laboratório disponíveis na tela de login para testar **RBAC + ABAC**:

| Usuário | Senha | Perfil | Escopo |
| :--- | :--- | :--- | :--- |
| `admin` | `Admin@123` | `ADMIN` | Acesso total (pedidos, outbox, auditoria .NET e anonimização LGPD) |
| `operator` | `Operator@123` | `OPERATOR` | Cria/lista pedidos apenas para `cust-operator-01` (ABAC) |
| `auditor` | `Auditor@123` | `AUDITOR` | Somente leitura de pedidos, outbox e auditoria/DLQ |

Outros serviços auxiliares locais:
- **RabbitMQ Management:** `http://localhost:15672` (`guest` / `guest`)
- **Prometheus:** `http://localhost:9090`
- **Grafana:** `http://localhost:3000` (`admin` / `admin`)

### Rodar os testes localmente

Produtor Kotlin (`JUnit 5 + Spring Security Test + H2`):
```bash
cd order-producer-kotlin
mvn test
```

Worker .NET 8 (`xUnit + FluentAssertions + EF Core InMemory`):
```bash
cd audit-worker-dotnet
dotnet test
```

Front-end Angular (`Jasmine + Karma`):
```bash
cd web-frontend-angular
npm ci
npm test -- --watch=false --browsers=ChromeHeadlessCI
```

## Documentação

- [Segurança e Privacidade (TLS, WAF, CSP, CSRF, Auth, RBAC/ABAC, LGPD)](./docs/security.md)
- [Detalhes de arquitetura e garantias de entrega](./docs/architecture.md)
- [Guia de revisão técnica (perguntas e respostas)](./docs/interview-guide.md)
- [ADR 001 - Transactional Outbox](./docs/adr/001-transactional-outbox.md)
- [ADR 002 - Contrato JSON entre Kotlin e .NET](./docs/adr/002-polyglot-jvm-dotnet.md)
