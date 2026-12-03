# Segurança e DevSecOps — EventBridge Lab

Este documento detalha as camadas de segurança aplicadas no gateway Nginx, no frontend Angular e nos três serviços de backend (Kotlin, .NET 8 e Ruby on Rails).

## 1. Borda HTTP, Rede e Containers

- **Containers non-root e hardening:** Todos os serviços customizados executam sem privilégios de `root` (`nginxinc/nginx-unprivileged` UID 101 no gateway e SPA, `USER app` no `.NET 8`, `USER railsuser` no Rails) e aplicam `security_opt: ["no-new-privileges:true"]`.
- **Segregação de redes Docker (`edge` vs `internal`):** A rede `edge` contém apenas o `gateway-nginx` e o `web-frontend-angular`. Bancos de dados (`postgres`), broker (`rabbitmq`) e backends ficam isolados na rede `internal`, sem portas abertas para fora do host.
- **HTTPS/TLS + HSTS:** A porta `80` redireciona (`301`) para `https://localhost` (`443`, TLS 1.2/1.3). Em dev, `entrypoint.sh` gera certificado autoassinado para `localhost`. O header `Strict-Transport-Security: max-age=31536000; includeSubDomains` força HTTPS.
- **WAF e Rate Limiting:** `waf.conf` bloqueia padrões de XSS, SQLi e Path Traversal (`403`). Nginx limita `/api/v1/auth/login` (`10r/m`) e `/api/v1/` (`30r/s`); a API Kotlin aplica `RateLimitFilter` e o Rails aplica `Rack::Attack`.

## 2. Proteções no Frontend e Navegador

- **CSP e XSS:** `Content-Security-Policy` com `script-src 'self'`, `object-src 'none'`, `frame-ancestors 'none'` e `base-uri 'self'`. Angular utiliza interpolação segura (`{{ }}`) sem `innerHTML` e validação estrita de regex nos formulários.
- **Clickjacking & MIME Sniffing:** `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, `Referrer-Policy` e `Permissions-Policy`.

## 3. Autenticação Real, Lockout, Refresh Rotation, CSRF e CORS

- **Zero segredos ou usuários hardcoded:** Segredos vivem em `.env` (gerado via `scripts/init-dev-env.*`), com fail-fast no profile `prod` se `JWT_SECRET` for padrão ou menor que 32 caracteres. O admin inicial é criado no boot via `BOOTSTRAP_ADMIN_PASSWORD` com BCrypt (custo 12).
- **Auto-cadastro seguro (`/api/v1/auth/register`):** Exige política de senha forte (10+ caracteres, maiúscula, minúscula, número e símbolo) e consentimento LGPD explícito, criando sempre com menor privilégio (`OPERATOR` + `customerScope = cust-<username>`).
- **Account Lockout:** 5 tentativas inválidas consecutivas bloqueiam a conta por 15 minutos (`423 Locked`), com registro em `security_audit_logs` e desbloqueio via painel Admin.
- **Cookies `HttpOnly` + Rotação de Refresh Token:** `eb_access_token` (JWT 15 min) e `eb_refresh_token` (7 dias, armazenado em SHA-256) trafegam em cookies `HttpOnly; SameSite=Strict; Secure`. O reuso de um refresh token já rotacionado revoga todas as sessões ativas do usuário.
- **CSRF e CORS:** `CookieCsrfTokenRepository.withHttpOnlyFalse()` + header `X-XSRF-TOKEN` validado em operações mutáveis; CORS restrito às origens declaradas em `CORS_ALLOWED_ORIGINS`.

## 4. Autorização (RBAC + ABAC) e Anti-SSRF (Rails)

- **RBAC:**
  - `POST /api/v1/orders`, `POST /api/v1/orders/{id}/cancel`: `ADMIN` ou `OPERATOR`.
  - `GET /api/v1/outbox/**`, `/api/v1/audits/**`, `/api/v1/notifications/**`: `ADMIN` ou `AUDITOR`.
  - `POST /api/v1/outbox/{id}/retry`, `/api/v1/audits/dead-letters/{id}/reprocess`, `POST/DELETE /api/v1/notifications/webhooks`, `/api/v1/admin/**`, `DELETE /api/v1/privacy/customers/{id}`: somente `ADMIN`.
- **ABAC (`customerScope`):** Usuários `OPERATOR` só criam, listam e cancelam pedidos dentro do seu próprio `customerScope`.
- **SSRF Guard & Webhooks HMAC (`notifications-service-rails`):** `SsrfGuard` exige `https://` e bloqueia `localhost`, `.local`, `.internal` e faixas privadas/loopback/metadata (`127.0.0.0/8`, `10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`, `169.254.0.0/16`, `::1`). Entregas externas são assinadas com `X-EventBridge-Signature: sha256=<hmac>`.

## 5. LGPD e Pipeline DevSecOps

- **LGPD (Art. 18):** Consentimento obrigatório no cadastro (`lgpd_consent_at`), mascaramento de `customerId` em logs (Kotlin, .NET e Rails), portabilidade (`GET /api/v1/privacy/my-data`) e anonimização (`DELETE /api/v1/privacy/customers/{id}`).
- **CI DevSecOps:** **Gitleaks** (detecção de segredos), **Trivy** (vulnerabilidades críticas e misconfigurações), **Brakeman** (SAST Rails), testes automatizados nos 4 stacks e teste E2E completo em Docker Compose.
