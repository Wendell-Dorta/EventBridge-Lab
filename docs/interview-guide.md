# Guia de Entrevista Técnica — EventBridge Lab

Use este roteiro para revisar os conceitos do projeto antes de entrevistas para vagas **Java/Kotlin** (Santander F1RST, Softtek, CERC) e **.NET** (Webmotors).

---

## 1. "Por que você usou Transactional Outbox em vez de publicar direto no RabbitMQ?"
**Resposta direta:**
> "Porque publicar direto no broker depois de salvar no banco cria uma condição de *dual-write*: não existe transação distribuída simples entre PostgreSQL e RabbitMQ. Se o banco commitar e o RabbitMQ cair logo em seguida, eu perco o evento. Com o Outbox, eu gravo o pedido e o evento na **mesma transação ACID** do PostgreSQL. Um relay (`OutboxPublisher`) lê os eventos `PENDING` e garante entrega *at-least-once* para o broker."

**Onde está no código:** `OrderService.kt` (gravação atômica) e `OutboxPublisher.kt` (relay com retentativa).

---

## 2. "Se o Outbox garante entrega *at-least-once*, como você evita processar o mesmo pedido duas vezes no consumidor?"
**Resposta direta:**
> "Assumindo que mensagens duplicadas vão acontecer em rede distribuída e tornando o consumidor **idempotente**. No produtor, cada evento nasce com um `eventId` único (UUID). No worker .NET, antes de inserir o registro de auditoria, consulto se aquele `EventId` já foi processado e mantenho uma constraint `UNIQUE` em `audit_records.EventId`. Se vier duplicado, incremento a métrica de duplicados e dou `BasicAck` sem reprocessar."

**Onde está no código:** `OrderEventProcessor.cs` e `AuditDbContext.cs` (`HasIndex(x => x.EventId).IsUnique()`).

---

## 3. "O que acontece se chegar uma mensagem corrompida na fila? Ela trava a fila para sempre?"
**Resposta direta:**
> "Não. Se eu devolvesse a mensagem com `requeue: true`, ela entraria em loop infinito (*poison pill*) consumindo CPU e travando o consumidor. No meu worker .NET, eu separo erros de contrato (`InvalidEventContractException`) de erros transitórios. Erros transitórios fazem retry curto até 3 vezes; erros de contrato ou falhas após esgotar retries recebem `BasicNack` com `requeue: false`, e o RabbitMQ roteia automaticamente pela Dead Letter Exchange (`eventbridge.orders.dlx`) para a fila `eventbridge.orders.audit.dlq`, além de registrar o motivo em `dead_letter_records`."

**Onde está no código:** `RabbitMqConfig.kt` (argumentos `x-dead-letter-exchange`) e `RabbitMqConsumerService.cs`.

---

## 4. "Qual a diferença entre `Idempotency-Key` no HTTP e `EventId` na mensageria?"
**Resposta direta:**
> "São camadas diferentes de proteção: o `Idempotency-Key` protege a borda HTTP contra retentativas do cliente (por exemplo, usuário clicou duas vezes ou app mobile deu retry após timeout), evitando criar dois pedidos. Já o `EventId` protege o consumidor assíncrono contra reentrega do RabbitMQ (por exemplo, worker processou o evento mas caiu antes de enviar o ACK)."

---

## 5. "Por que você integrou Kotlin/Spring Boot com C#/.NET 8 em vez de fazer tudo em uma linguagem só?"
**Resposta direta:**
> "Em empresas grandes como bancos e marketplaces, times diferentes usam stacks diferentes (legados em .NET convivendo com APIs novas em Java/Kotlin, ou vice-versa). Fiz esse laboratório justamente para provar interoperabilidade real: contrato JSON versionado, cuidado com tipos como `BigDecimal` -> `decimal` e `Instant` -> `DateTimeOffset`, e observabilidade unificada no mesmo Prometheus."

---

## 6. Perguntas rápidas de C# / .NET (foco Webmotors) e Kotlin / Spring (foco Santander)
- **Por que `IServiceScopeFactory` dentro do `BackgroundService` em .NET?**  
  Porque `BackgroundService` é registrado como `Singleton`, enquanto `AuditDbContext` (EF Core) é `Scoped`. Injetar `DbContext` direto no construtor do `BackgroundService` causaria erro de *captive dependency* / concorrência de thread. Criar um `IServiceScope` por mensagem garante um `DbContext` limpo por operação.
- **Por que `all-open` e `no-arg` no `kotlin-maven-plugin`?**  
  Classes em Kotlin são `final` por padrão. O Spring precisa de proxies dinâmicos (CGLIB) para `@Configuration`, `@Service` e `@Transactional` (`plugin: spring`), e o Hibernate/JPA precisa de construtor sem argumentos via reflection para entidades `@Entity` (`plugin: jpa`).
- **Por que `open-in-view: false` no `application.yml`?**  
  Para evitar que conexões do pool HikariCP fiquem presas durante a serialização HTTP, forçando que todas as consultas necessárias aconteçam dentro da camada de serviço transacional.
