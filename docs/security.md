# Segurança e Privacidade — EventBridge Lab

Este documento resume as camadas de segurança implementadas no frontend Angular, no proxy reverso Nginx e nos dois serviços backend (Kotlin/Spring Boot 3 e C#/.NET 8).

## 1. Borda HTTP, TLS e Proxy Reverso (`infra/nginx`)

- **HTTPS/TLS + HSTS:** A porta `80` redireciona (`301`) para `https://localhost` (`443`, TLS 1.2/1.3). Em ambiente local, `entrypoint.sh` gera um certificado autoassinado para `localhost` com `openssl`. O header `Strict-Transport-Security: max-age=31536000; includeSubDomains` força o uso de HTTPS.
- **Isolamento de serviços:** `order-producer-kotlin` (`8080`) e `audit-worker-dotnet` (`8081`) ficam expostos apenas na rede interna Docker (`expose`), obrigando todo tráfego externo a passar pelo proxy reverso. Endpoints de métricas (`/actuator/prometheus` e `/metrics`) não são publicados pelo Nginx externo.
- **WAF básico (`waf.conf`):** Bloqueia padrões comuns de XSS (`<script`, `javascript:`, `onerror=`), SQL Injection (`union select`, `drop table`, `;--`) e Path Traversal (`../`, `etc/passwd`) com `403 Forbidden`.
- **Rate Limiting no proxy e na API:** Nginx limita `/api/v1/auth/login` a `5 req/min` e demais rotas `/api/v1/` a `30 req/s`. A API Kotlin também aplica `RateLimitFilter` por IP (`5 req/min` no login e `60 req/min` nas rotas gerais), retornando `429 Too Many Requests`.

## 2. Proteções no Frontend e Navegador

- **Prevenção contra XSS e CSP:**
  - `Content-Security-Policy` restritiva com `script-src 'self'`, `object-src 'none'`, `frame-ancestors 'none'` e `base-uri 'self'`.
  - Angular usa interpolação segura (`{{ }}`) sem `innerHTML` nem `bypassSecurityTrust*`, além de validação por regex no formulário (`^[a-zA-Z0-9._-]+$`).
- **Clickjacking:** Bloqueado duplamente com `X-Frame-Options: DENY` e `frame-ancestors 'none'` na CSP.
- **MIME Sniffing e vazamento de referrer:** `X-Content-Type-Options: nosniff`, `Referrer-Policy: strict-origin-when-cross-origin` e `Permissions-Policy`.

## 3. Autenticação, Sessão, CSRF e CORS

- **Armazenamento seguro de tokens:** Os tokens nunca vão para `localStorage` ou `sessionStorage`. O login emite dois cookies `HttpOnly; SameSite=Strict; Secure`:
  - `eb_access_token`: JWT HS256 de curta duração (**15 minutos**).
  - `eb_refresh_token`: token aleatório de 256 bits (**7 dias**), armazenado no PostgreSQL apenas em hash **SHA-256** (`refresh_tokens`).
- **Rotação de Refresh Token e detecção de reuso:** Cada chamada a `POST /api/v1/auth/refresh` invalida o refresh token anterior e emite um novo par. Se um token já revogado for reutilizado, todas as sessões ativas daquele usuário são revogadas automaticamente.
- **Proteção contra CSRF:** `CookieCsrfTokenRepository.withHttpOnlyFalse()` emite `XSRF-TOKEN` (`SameSite=Strict`), lido automaticamente pelo `HttpClient` do Angular e enviado no header `X-XSRF-TOKEN` em requisições mutáveis (`POST`, `DELETE`).
- **CORS restritivo:** Origens explícitas (`CORS_ALLOWED_ORIGINS`), `allowCredentials = true`, apenas métodos `GET, POST, DELETE, OPTIONS` e headers permitidos declarados explicitamente.

## 4. Autorização (RBAC + ABAC) e Sanitização

- **RBAC (Role-Based Access Control):**
  - `POST /api/v1/orders`: `ADMIN` ou `OPERATOR`.
  - `GET /api/v1/outbox/stats`, `/api/v1/audits`, `/api/v1/audits/dead-letters`: `ADMIN` ou `AUDITOR`.
  - `DELETE /api/v1/privacy/customers/{customerId}`: apenas `ADMIN`.
- **ABAC (Attribute-Based Access Control):** O claim `customerScope` limita usuários `OPERATOR` a criarem e consultarem pedidos apenas do próprio cliente atribuído (`cust-operator-01`), retornando `403 Forbidden` para outros clientes.
- **Validação no Backend:** `CreateOrderRequest` valida `customerId` por regex estrita, `amount > 0` e código ISO de moeda (`^[A-Z]{3}$`). O worker `.NET 8` valida o JWT compartilhado em cookie `eb_access_token` antes de expor `/api/v1/audits`.

## 5. LGPD e Privacidade

- **Minimização e mascaramento em logs:** Tanto o serviço Kotlin quanto o worker `.NET 8` mascaram `customerId` ao gravar logs (`cu***01`).
- **Anonimização (Art. 18 LGPD):** Administradores podem acionar `DELETE /api/v1/privacy/customers/{customerId}` (ou o botão **Anonimizar** na interface), substituindo o identificador do titular nos pedidos por `ANON-<hash>` sem comprometer a integridade contábil/financeira.
