# System Design, Otimização Algorítmica (Big O) e DevSecOps

Este documento registra a análise técnica e as otimizações aplicadas após auditoria completa de **System Design**, **Complexidade Assintótica / Estruturas de Dados** e **Segurança (AppSec & Containers)** no EventBridge Lab.

---

## 1. System Design & Concorrência Distribuída

| Componente | Gargalo / Risco Original | Solução Aplicada |
|---|---|---|
| **Outbox Poller (Kotlin)** | Dois nós podiam ler os mesmos 50 eventos (`findTop50...`) e publicá-los duplicados, além de retry em intervalo fixo sem backoff. | **`FOR UPDATE SKIP LOCKED`** (`@Lock(PESSIMISTIC_WRITE)` + `jakarta.persistence.lock.timeout = -2`) em `OutboxEventRepository.claimPendingBatch`, combinado com **Exponential Backoff + Jitter** (`min(60s, 2^retry) + random(0..500ms)`) via coluna `next_attempt_at`. |
| **Idempotência de Pedidos** | Janela TOCTOU entre `findByIdempotencyKey` e `save` em requisições paralelas com a mesma `Idempotency-Key`. | `saveAndFlush` protegido pelo índice único `ux_orders_idempotency_key` com fallback idempotente em `DataIntegrityViolationException`. |
| **Idempotência dos Consumidores (.NET & Rails)** | Corrida entre múltiplas instâncias consumindo a mesma mensagem resultava em `DbUpdateException` / `RecordNotUnique` jogada na DLQ. | Tratamento explícito de violação de unicidade (`23505` no EF Core e `ActiveRecord::RecordNotUnique` no Rails), convertendo colisão concorrente em descarte idempotente seguro. |
| **Refresh Token Stampede (Angular)** | Múltiplas chamadas `401` simultâneas disparavam N `POST /auth/refresh` paralelos; o segundo acionava `TOKEN_REUSE_REVOKED` e derrubava a sessão do usuário. | **Single-flight mutex** em `AuthService.refresh()` com `shareReplay(1)` + `finalize(...)`: requisições concorrentes aguardam o mesmo refresh em voo. |
| **Graceful Shutdown & Container Limits** | Encerramento abrupto (`SIGTERM`) durante transações; containers de aplicação sem limites de memória/PID ou `cap_drop`. | `server.shutdown: graceful` no Spring Boot, healthchecks reais no Docker Compose, `cap_drop: [ALL]`, `pids_limit` e `mem_limit` nos containers de aplicação. |

---

## 2. Análise Big O, Algoritmos e Estruturas de Dados

| Ponto Auditado | Complexidade Antes | Otimização / Estrutura | Complexidade Depois |
|---|---|---|---|
| **Rate Limiter (`RateLimitFilter.kt`)** | `ConcurrentHashMap` sem limite de crescimento ($O(K)$ ilimitado → risco de OOM) e janela fixa com pico 2× na borda do minuto. | **Sliding Window Counter** com eviction amortizada de buckets expirados e teto rígido `MAX_BUCKETS = 10_000`. | **$O(1)$ tempo**, memória limitada **$O(K_{\max})$** |
| **Consultas de Pedidos, Auditoria e Outbox** | Ordenação e filtros em `orders`, `audit_records`, `dead_letter_records`, `notification_deliveries` e `refresh_tokens` caíam em Sequential Scan $O(N \log N)$. | Índices compostos **B-Tree** em Postgres (`V4__indexes_and_outbox_backoff.sql`, `AuditDbContext.cs`, migration Rails `202612030003`) alinhados às cláusulas `WHERE` + `ORDER BY`. | **$O(\log N + k)$** por página de tamanho $k$ |
| **Estatísticas do Outbox** | 3 consultas separadas `COUNT(*)` por status (3 round-trips). | Consulta única `SELECT o.status, COUNT(o) FROM OutboxEvent o GROUP BY o.status`. | **1 round-trip**, scan indexado único |
| **Listagem Admin de Usuários** | `findAll().sortedBy { it.createdAt }`: carregava toda a tabela em RAM + Timsort $O(N \log N)$. | Query paginada ordenada pelo índice `ix_users_created_at` (`findAllByOrderByCreatedAtAsc`). | **$O(\log N + k)$** com limite por página |
| **Matching de Eventos nos Webhooks (Rails)** | `N` consultas `NotificationDelivery.find_by` (N+1) + `split(",").map.include?` ($O(M)$) por evento. | Pré-carregamento em **Hash Map / Set** (`index_by(&:target_url)`) em 1 query + `Set` memoizado em `WebhookEndpoint#handles_event?`. | **1 query** + lookup **$O(1)$ amortizado** |
| **Limpeza de Refresh Tokens Expirados** | Tokens revogados/expirados nunca eram removidos da tabela. | Job agendado (`@Scheduled(cron = "0 0 * * * *")`) usando `ix_refresh_tokens_expires_at`. | Crescimento estacionário da tabela |

---

## 3. Segurança & Hardening

- **Anti-IP Spoofing:** Nginx agora sobrescreve `X-Forwarded-For` com `$remote_addr` (`$proxy_add_x_forwarded_for` permitia ao cliente injetar IP falso à esquerda para burlar o Rate Limiter). O `RateLimitFilter` prioriza `X-Real-IP`.
- **Prevenção de Enumeração por Timing:** `AuthService.login` executa verificação BCrypt constante contra um hash *dummy* quando o usuário não existe ou está inativo, retornando a mesma mensagem `"Invalid username or password"`.
- **Proteção contra DoS em BCrypt:** `LoginRequest.password` limitado a `@Size(max = 72)`.
- **SSRF Guard com Pinagem DNS e Normalização IPv4-Mapped IPv6:** `SsrfGuard` normaliza `::ffff:127.0.0.1` (`addr.native if addr.ipv4_mapped?`), exige resolução pública no envio e fixa o IP validado (`http.ipaddr`) em `Net::HTTP` sem seguir redirecionamentos (`3xx` tratado como falha), mitigando **DNS Rebinding (TOCTOU)**.
- **CSRF Double-Submit em Todos os Backends Web:** Além do Spring Boot, o **Rails** (`ApplicationController#verify_csrf_for_cookie_auth!`) e o **.NET 8** (`Program.cs` usando `CryptographicOperations.FixedTimeEquals`) validam `X-XSRF-TOKEN == XSRF-TOKEN` sempre que a sessão usa cookie `HttpOnly` `eb_access_token`.
- **Auto-lockout Protegido & Erros Controlados:** `AdminController` impede que um administrador remova a própria role `ADMIN` ou desative a própria conta; `GlobalExceptionHandler` trata `UserNotFoundException` (`404`), `IllegalArgumentException` (`400`) e fallback `500` em RFC 7807 `ProblemDetail` sem expor stack traces.
