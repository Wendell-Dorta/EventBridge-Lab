# 🌉 EventBridge Lab — Arquitetura Orientada a Eventos Poliglota (Kotlin/Spring Boot 3 + .NET 8)

[![CI](https://github.com/Wendell-Dorta/EventBridge-Lab/actions/workflows/ci.yml/badge.svg)](https://github.com/Wendell-Dorta/EventBridge-Lab/actions/workflows/ci.yml)
[![Kotlin](https://img.shields.io/badge/Kotlin-1.9.25-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Java](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.4.3-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![.NET](https://img.shields.io/badge/.NET-8.0-512BD4?logo=dotnet&logoColor=white)](https://dotnet.microsoft.com/)
[![RabbitMQ](https://img.shields.io/badge/RabbitMQ-3.13-FF6600?logo=rabbitmq&logoColor=white)](https://www.rabbitmq.com/)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?logo=postgresql&logoColor=white)](https://www.postgresql.org/)
[![Prometheus](https://img.shields.io/badge/Prometheus-Metrics-E6522C?logo=prometheus&logoColor=white)](https://prometheus.io/)

> Laboratório prático de **interoperabilidade entre ecossistemas JVM e .NET** usando mensageria assíncrona, **Transactional Outbox**, **Idempotência ponta a ponta**, **Retry + Dead Letter Queue (DLQ)** e **Observabilidade com Prometheus & Grafana**.

---

## 📌 Problema que este projeto resolve

Em ambientes corporativos reais (bancos, marketplaces e plataformas SaaS), é comum encontrar serviços novos em **Java/Kotlin** precisando se comunicar de forma confiável com workers ou sistemas legados/satélites em **C#/.NET** (ou vice-versa).

Uma abordagem ingênua — salvar no banco e logo depois chamar `rabbitTemplate.send()` — sofre do clássico **problema de dual-write**: se o banco commitar e o broker estiver fora do ar (ou a instância reiniciar antes do envio), **o evento se perde silenciosamente**.

O **EventBridge Lab** resolve esse problema de ponta a ponta:

1. **Produtor (`order-producer-kotlin`)**: salva o pedido (`orders`) e o evento (`outbox_events`) na **mesma transação ACID** no PostgreSQL, com suporte a `Idempotency-Key` no endpoint HTTP.
2. **Relay Assíncrono (`OutboxPublisher`)**: lê eventos `PENDING` em background, publica no **RabbitMQ** com header `X-Correlation-Id`, realiza retentativas controladas e marca `PUBLISHED` (ou `FAILED` após atingir o limite).
3. **Consumidor (`audit-worker-dotnet`)**: um `BackgroundService` em **C# / .NET 8** consome a fila, valida o contrato JSON, aplica **deduplicação idempotente** por `EventId` no banco de auditoria (`audit_db`), faz **retry** em falhas transitórias e roteia *poison messages* para a **Dead Letter Queue (`eventbridge.orders.audit.dlq`)** + tabela `dead_letter_records`.
4. **Observabilidade**: ambos os serviços expõem métricas Prometheus (`/actuator/prometheus` no Kotlin e `/metrics` no .NET), coletadas pelo Prometheus e prontas para visualização no Grafana.

---

## 🏗️ Arquitetura do Fluxo

```mermaid
flowchart LR
    Client["Cliente HTTP"] -->|"POST /api/v1/orders<br/>Header: Idempotency-Key"| API["Order Producer API<br/>(Kotlin + Spring Boot 3)"]

    subgraph PG_Orders["PostgreSQL - orders_db"]
        Orders[(orders)]
        Outbox[(outbox_events)]
    end

    API -->|"1. Transação ACID única"| Orders
    API -->|"1. Transação ACID única"| Outbox

    Relay["OutboxPublisher<br/>(@Scheduled)"] -->|"2. Lê PENDING"| Outbox
    Relay -->|"3. Publica JSON + X-Correlation-Id"| Exchange["RabbitMQ TopicExchange<br/>eventbridge.orders.exchange"]

    Exchange -->|"routing-key: order.created"| Queue["Queue<br/>eventbridge.orders.audit.queue"]
    Queue -->|"4. Consome + Retry (3x)"| Worker["Audit Worker<br/>(C# / .NET 8 BackgroundService)"]

    Worker -->|"5a. Contrato inválido / falha permanente"| DLX["Dead Letter Exchange<br/>eventbridge.orders.dlx"]
    DLX --> DLQ["DLQ<br/>eventbridge.orders.audit.dlq"]

    subgraph PG_Audit["PostgreSQL - audit_db"]
        AuditRec[(audit_records)]
        DLQRec[(dead_letter_records)]
    end

    Worker -->|"5b. Check EventId + Persist"| AuditRec
    Worker -->|"5c. Registra motivo da falha"| DLQRec

    API -.->|"/actuator/prometheus"| Prom["Prometheus"]
    Worker -.->|"/metrics"| Prom
    Prom --> Grafana["Grafana"]
```

---

## 🧰 Stack Tecnológica

| Componente | Tecnologia | Responsabilidade |
| :--- | :--- | :--- |
| **Produtor HTTP + Outbox** | Kotlin 1.9, Java 21, Spring Boot 3.4, Spring Data JPA, Flyway, Spring AMQP, SpringDoc OpenAPI | Recebe pedidos idempotentes, garante persistência atômica (Orders + Outbox) e publica eventos |
| **Worker Consumidor** | C# 12, .NET 8, `BackgroundService`, EF Core 8 (Npgsql), `RabbitMQ.Client`, Serilog, `prometheus-net` | Consome eventos da fila, garante idempotência por `EventId`, executa retry/DLQ e expõe API de auditoria |
| **Mensageria** | RabbitMQ 3.13 (Management) | Roteamento via `TopicExchange`, filas duráveis e Dead Letter Exchange (`DLX`) |
| **Persistência** | PostgreSQL 16 (bancos isolados `orders_db` e `audit_db`) | Isolamento de dados por serviço (*Database-per-Service*) |
| **Observabilidade** | Micrometer + Prometheus + Grafana | Métricas de criação, publicação, duplicidade, DLQ e latência de processamento |
| **Qualidade & CI** | JUnit 5, Mockito-Kotlin, MockMvc, H2, xUnit, FluentAssertions, EF InMemory, GitHub Actions | Testes automatizados independentes de Docker rodando a cada push/PR |

---

## 📂 Estrutura do Repositório

```text
EventBridge-Lab/
├── .github/workflows/ci.yml               # Pipeline CI (Java 21 + .NET 8 em paralelo)
├── docker-compose.yml                     # Orquestração completa (PG, RabbitMQ, APIs, Prometheus, Grafana)
├── docs/
│   ├── architecture.md                    # Aprofundamento em Outbox, Idempotência, DLQ e Contrato JSON
│   ├── interview-guide.md                 # Guia de perguntas & respostas para entrevistas técnicas
│   └── adr/
│       ├── 001-transactional-outbox.md    # ADR 001: Por que Transactional Outbox vs Dual-Write
│       └── 002-polyglot-jvm-dotnet.md     # ADR 002: Contrato JSON versionado entre Kotlin e .NET
├── infra/
│   ├── postgres/init-databases.sql        # Criação dos bancos orders_db e audit_db
│   ├── prometheus/prometheus.yml          # Scrape dos alvos Kotlin (:8080) e .NET (:8081)
│   └── grafana/provisioning/datasources/  # Datasource Prometheus pré-configurado
├── order-producer-kotlin/                 # Serviço Produtor (Kotlin + Spring Boot 3)
└── audit-worker-dotnet/                   # Worker Consumidor (C# + .NET 8)
```

---

## ▶️ Como Executar

### Opção 1 — Ambiente Completo com Docker Compose

```bash
docker compose up --build -d
```

Serviços disponíveis após a subida:

| Serviço | URL | Credenciais padrão |
| :--- | :--- | :--- |
| **Order Producer API (Swagger)** | `http://localhost:8080/swagger-ui.html` | — |
| **Order Producer Metrics** | `http://localhost:8080/actuator/prometheus` | — |
| **Audit Worker API** | `http://localhost:8081/api/v1/audits` | — |
| **Audit Worker Metrics** | `http://localhost:8081/metrics` | — |
| **RabbitMQ Management** | `http://localhost:15672` | `guest` / `guest` |
| **Prometheus** | `http://localhost:9090` | — |
| **Grafana** | `http://localhost:3000` | `admin` / `admin` |

### Opção 2 — Rodar Apenas os Testes Automatizados (Sem Docker)

**Produtor Kotlin (JUnit 5 + Mockito + MockMvc + H2):**
```bash
cd order-producer-kotlin
mvn test
```

**Worker .NET 8 (xUnit + FluentAssertions + EF Core InMemory):**
```bash
cd audit-worker-dotnet
dotnet test
```

---

## 🧪 Testando o Fluxo na Prática (`curl`)

### 1. Criar um pedido com `Idempotency-Key`
```bash
curl -i -X POST http://localhost:8080/api/v1/orders \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: pedido-checkout-001" \
  -d '{
    "customerId": "cliente-wendell-01",
    "amount": 249.90,
    "currency": "BRL"
  }'
```
> Retorna **`201 Created`**. O pedido e o evento na `outbox_events` foram salvos na mesma transação.

### 2. Reenviar a mesma requisição (Teste de Idempotência)
```bash
curl -i -X POST http://localhost:8080/api/v1/orders \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: pedido-checkout-001" \
  -d '{
    "customerId": "cliente-wendell-01",
    "amount": 249.90,
    "currency": "BRL"
  }'
```
> Retorna **`200 OK`** com o mesmo pedido existente, **sem criar registro duplicado** nem disparar novo evento no Outbox.

### 3. Verificar Outbox e Auditoria no Worker .NET
```bash
# Status do Outbox no serviço Kotlin
curl http://localhost:8080/api/v1/outbox/stats

# Registros auditados pelo worker .NET 8
curl http://localhost:8081/api/v1/audits

# Eventuais poison messages enviadas à DLQ
curl http://localhost:8081/api/v1/audits/dead-letters
```

---

## 📚 Documentação Adicional

- [Arquitetura Detalhada e Garantias de Entrega](./docs/architecture.md)
- [Guia de Estudo & Entrevista Técnica (Java/Kotlin/.NET/Mensageria)](./docs/interview-guide.md)
- [ADR 001 — Adoção do Padrão Transactional Outbox](./docs/adr/001-transactional-outbox.md)
- [ADR 002 — Interoperabilidade Poliglota JVM + .NET via JSON Versionado](./docs/adr/002-polyglot-jvm-dotnet.md)

---

## 👤 Autor

**Wendell Dorta** — Desenvolvedor Back-end (Java / Kotlin / .NET)  
[LinkedIn](https://www.linkedin.com/in/wendell-dorta/) • [GitHub](https://github.com/Wendell-Dorta)
