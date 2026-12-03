# Guia de Entrevista Técnica — EventBridge Lab

Roteiro rápido para revisar os conceitos de arquitetura distribuída, Ruby on Rails, Angular, .NET e DevSecOps implementados no projeto.

## 1. Por que usar Transactional Outbox com fan-out no RabbitMQ?
Para eliminar *dual-write* entre PostgreSQL e RabbitMQ. O pedido (`CREATED` ou `CANCELLED`) e o evento (`order.created` / `order.cancelled`) nascem juntos na mesma transação. O RabbitMQ faz *fan-out* via `TopicExchange` (`order.#`) para o worker `.NET 8` (auditoria) e o serviço `Rails` (notificações/webhooks) de forma totalmente desacoplada.

## 2. Como você protegeu o serviço Ruby on Rails contra SSRF?
Como o serviço permite que administradores cadastrem URLs de webhook para receber notificações, um atacante poderia tentar apontar o servidor para `http://127.0.0.1` ou `http://169.254.169.254/latest/meta-data/`. O `SsrfGuard` (`notifications-service-rails/app/services/ssrf_guard.rb`) obriga `https://`, bloqueia hostnames locais e valida o IP (inclusive após resolução DNS) contra faixas privadas, loopback e link-local antes de salvar e antes de disparar o `Net::HTTP`. Além disso, o payload vai assinado com `X-EventBridge-Signature` (HMAC-SHA256).

## 3. Como funciona a autenticação unificada entre Kotlin, .NET 8, Rails e Angular?
O serviço Kotlin autentica contra a tabela `users` (BCrypt custo 12, lockout após 5 falhas), emite um JWT HS256 de 15 minutos em cookie `HttpOnly; SameSite=Strict; Secure` (`eb_access_token`) e um refresh token rotacionado em banco (SHA-256). Tanto o `.NET 8` quanto o `Rails` validam o mesmo cookie JWT na borda interna, aplicando RBAC por role (`ADMIN`, `OPERATOR`, `AUDITOR`), enquanto o Angular nunca toca o JWT em `localStorage` e envia o `X-XSRF-TOKEN` automaticamente contra CSRF.

## 4. Quais práticas de DevSecOps estão aplicadas?
- Zero credenciais hardcoded (`.env` gerado por script com segredos aleatórios e fail-fast em `prod`).
- Containers executando como usuário não-root (`nginx-unprivileged`, `app` no .NET, `railsuser` no Rails) e `no-new-privileges:true`.
- Segregação de rede (`edge` vs `internal`), TLS/HSTS, CSP restritiva (`script-src 'self'`), WAF no Nginx e Rate Limiting em múltiplas camadas.
- Pipeline CI com **Gitleaks**, **Trivy**, **Brakeman** (SAST Rails), testes unitários/integrados nos 4 stacks e teste E2E completo em Docker Compose.
