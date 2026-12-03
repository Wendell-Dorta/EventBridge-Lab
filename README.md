# EventBridge Lab

[![CI](https://github.com/Wendell-Dorta/EventBridge-Lab/actions/workflows/ci.yml/badge.svg)](https://github.com/Wendell-Dorta/EventBridge-Lab/actions/workflows/ci.yml)

Aplicação orientada a eventos que integra quatro ecossistemas — **Angular 19 + Bootstrap 5**, **Kotlin (Spring Boot 3)**, **C# (.NET 8)** e **Ruby on Rails 8** — através do **RabbitMQ**, protegidos por um proxy reverso **Nginx (HTTPS/WAF)** e com práticas completas de **DevSecOps**, **LGPD** e otimizações de alta concorrência.

O foco do projeto é resolver cenários reais de produção: evitar perda de eventos após o `COMMIT` (*Transactional Outbox*), impedir processamento duplicado (idempotência no HTTP e nos consumidores), suportar *fan-out* de eventos (`order.created` e `order.cancelled`) para múltiplos serviços independentes e aplicar defesa em profundidade.

## Arquitetura

```mermaid
flowchart LR
    Browser["Angular 19 + Bootstrap 5"] -->|"HTTPS + X-XSRF-TOKEN + Cookies HttpOnly"| Proxy["Nginx Unprivileged Proxy<br/>TLS + HSTS + CSP + WAF + Rate Limit"]

    Proxy -->|"/api/v1/orders, /auth, /admin, /privacy"| API["order-producer-kotlin<br/>(Spring Boot 3 + Spring Security)"]
    Proxy -->|"/api/v1/audits"| Worker["audit-worker-dotnet<br/>(.NET 8 + JWT Auth)"]
    Proxy -->|"/api/v1/notifications"| Rails["notifications-service-rails<br/>(Rails 8 + SSRF Guard + HMAC + CSRF)"]
    Proxy -->|"/"| Browser

    API -->|"Transação ACID"| OrdersDB[("PostgreSQL (orders_db)<br/>orders, outbox_events, users, refresh_tokens, security_audit_logs")]
    API -->|"OutboxPublisher (order.created / order.cancelled)"| Rabbit["RabbitMQ<br/>TopicExchange (order.#) + DLX/DLQ"]
    Rabbit -->|"Auditoria"| Worker
    Rabbit -->|"Webhooks / Notificações"| RailsConsumer["notifications-consumer-rails<br/>(Bunny Worker)"]
    Worker --> AuditDB[("PostgreSQL (audit_db)<br/>audit_records, dead_letter_records")]
    RailsConsumer --> RailsDB[("PostgreSQL (notifications_db)<br/>webhook_endpoints, notification_deliveries")]
```

## Stack

- **Front-end:** Angular 19 (Standalone), Bootstrap 5, TypeScript, Jasmine & Karma.
- **Produtor:** Kotlin 1.9, Java 21, Spring Boot 3.4, Spring Security, JJWT, Spring Data JPA, Flyway, Micrometer.
- **Worker de Auditoria:** C#, .NET 8, `BackgroundService`, JwtBearer Auth, EF Core 8 (Npgsql), `RabbitMQ.Client`, Serilog, `prometheus-net`.
- **Serviço de Notificações:** Ruby 3.3, Rails 8.0 (API-only), Bunny (RabbitMQ), Rack::Attack, JWT, CSRF Double-Submit, SSRF Guard com pinagem DNS, RSpec e Brakeman (SAST).
- **Gateway & DevSecOps:** Nginx Unprivileged (TLS, HSTS, CSP, WAF, Rate Limit), redes Docker segregadas (`edge`/`internal`), containers non-root, `no-new-privileges`, Gitleaks e Trivy no CI.

## Estrutura de pastas

```text
EventBridge-Lab/
├── .github/workflows/ci.yml        # 6 jobs: Gitleaks/Trivy, Kotlin, .NET, Rails+Brakeman, Angular, Docker E2E
├── .env.example                    # Template de variáveis (sem segredos reais no Git)
├── scripts/                        # Geradores de .env com segredos aleatórios (ps1/sh)
├── docker-compose.yml              # Stack completa com redes edge/internal
├── web-frontend-angular/           # Painel Angular + Bootstrap + Jasmine/Karma
├── order-producer-kotlin/          # API HTTP + Security + Users/Lockout + Outbox + Admin + LGPD
├── audit-worker-dotnet/            # Worker RabbitMQ + Paginação + Reprocessamento DLQ
├── notifications-service-rails/    # API Rails + Bunny Consumer + SSRF Guard + Webhooks HMAC
├── infra/                          # Nginx (HTTPS/WAF), init Postgres, Prometheus e Grafana
└── docs/                           # Arquitetura, segurança, ADRs e guia de revisão
```

## Como rodar

### Subida rápida em um comando (recomendado)

No Windows (PowerShell):
```powershell
.\scripts\up.ps1
```

No Linux / macOS:
```bash
./scripts/up.sh
```

Esse script gera o `.env` criptográfico se ainda não existir, garante um volume PostgreSQL limpo na inicialização inicial e sobe toda a stack com `docker compose up --build -d`.

> **Erro ao rodar `docker compose` diretamente (`required variable ... is missing a value` ou erro de senha no PostgreSQL)?**
> Significa que o arquivo `.env` ainda não foi criado ou há um volume antigo (`eventbridge-lab_postgres_data`) inicializado com credenciais anteriores. Rode `.\scripts\up.ps1 -ResetVolumes` (ou `docker compose down -v && .\scripts\init-dev-env.ps1 && docker compose up --build -d`).

Acesse **`https://localhost`** no navegador (aceite o alerta do certificado autoassinado de desenvolvimento local). Você também pode criar novas contas `OPERATOR` diretamente em `/register` (com política de senha forte e consentimento LGPD).

Serviços auxiliares locais (ligados apenas em `127.0.0.1`):
- **RabbitMQ Management:** `http://localhost:15672`
- **Prometheus:** `http://localhost:9090`
- **Grafana:** `http://localhost:3000`

### 3. Rodar os testes localmente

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

Serviço Rails (`RSpec + Brakeman` — requer PostgreSQL local ou Docker):
```bash
cd notifications-service-rails
bundle exec rspec
bundle exec brakeman -q --no-pager
```

Front-end Angular (`Jasmine + Karma`):
```bash
cd web-frontend-angular
npm ci
npx ng test --watch=false --browsers=ChromeHeadlessCI
```

## Documentação

- [System Design, Análise Big O, Índices e Mitigações AppSec](./docs/system-design-and-optimization.md)
- [Segurança e DevSecOps (TLS, WAF, CSP, CSRF, Auth, Lockout, RBAC/ABAC, SSRF, LGPD)](./docs/security.md)
- [Detalhes de arquitetura e garantias de entrega](./docs/architecture.md)
- [Guia de revisão técnica (perguntas e respostas)](./docs/interview-guide.md)
- [ADR 001 - Transactional Outbox](./docs/adr/001-transactional-outbox.md)
- [ADR 002 - Contrato JSON entre Kotlin, .NET e Rails](./docs/adr/002-polyglot-jvm-dotnet.md)
