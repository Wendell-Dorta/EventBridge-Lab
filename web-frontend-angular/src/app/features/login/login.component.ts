import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { AuthService } from '../../core/services/auth.service';

interface DemoAccount {
  label: string;
  username: string;
  password: string;
  description: string;
}

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule],
  template: `
    <div class="container py-5">
      <div class="row justify-content-center">
        <div class="col-md-6 col-lg-5">
          <div class="card shadow-sm border-0">
            <div class="card-body p-4">
              <h1 class="h4 fw-bold mb-1">EventBridge Lab</h1>
              <p class="text-muted small mb-4">
                Sessão segura via cookie <code>HttpOnly</code>, rotação de refresh token e proteção CSRF.
              </p>

              @if (errorMessage()) {
                <div class="alert alert-danger py-2 small" role="alert">
                  {{ errorMessage() }}
                </div>
              }

              <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
                <div class="mb-3">
                  <label for="username" class="form-label fw-semibold">Usuário</label>
                  <input
                    id="username"
                    type="text"
                    class="form-control"
                    formControlName="username"
                    autocomplete="username"
                    [class.is-invalid]="form.controls.username.touched && form.controls.username.invalid"
                  />
                  <div class="invalid-feedback">Informe o usuário (mínimo 3 caracteres).</div>
                </div>

                <div class="mb-3">
                  <label for="password" class="form-label fw-semibold">Senha</label>
                  <input
                    id="password"
                    type="password"
                    class="form-control"
                    formControlName="password"
                    autocomplete="current-password"
                    [class.is-invalid]="form.controls.password.touched && form.controls.password.invalid"
                  />
                  <div class="invalid-feedback">Informe a senha (mínimo 6 caracteres).</div>
                </div>

                <button
                  type="submit"
                  class="btn btn-primary w-100"
                  [disabled]="loading()"
                >
                  {{ loading() ? 'Autenticando...' : 'Entrar' }}
                </button>
              </form>

              <hr class="my-4" />

              <p class="small text-muted fw-semibold mb-2">Contas de laboratório (RBAC + ABAC):</p>
              <div class="d-grid gap-2">
                @for (acc of demoAccounts; track acc.username) {
                  <button
                    type="button"
                    class="btn btn-outline-secondary btn-sm text-start card-demo"
                    (click)="fillDemo(acc)"
                  >
                    <div class="fw-semibold">{{ acc.label }} (<code>{{ acc.username }}</code>)</div>
                    <div class="small text-muted">{{ acc.description }}</div>
                  </button>
                }
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  `
})
export class LoginComponent implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);

  readonly loading = signal(false);
  readonly errorMessage = signal<string | null>(null);

  readonly demoAccounts: DemoAccount[] = [
    {
      label: 'Administrador',
      username: 'admin',
      password: 'Admin@123',
      description: 'Acesso total: pedidos, outbox, auditoria (.NET) e anonimização LGPD.'
    },
    {
      label: 'Operador (ABAC)',
      username: 'operator',
      password: 'Operator@123',
      description: 'Restrito ao cliente cust-operator-01; sem acesso à auditoria/outbox.'
    },
    {
      label: 'Auditor',
      username: 'auditor',
      password: 'Auditor@123',
      description: 'Somente leitura de pedidos, outbox e logs de auditoria/DLQ.'
    }
  ];

  readonly form = this.fb.nonNullable.group({
    username: ['', [Validators.required, Validators.minLength(3)]],
    password: ['', [Validators.required, Validators.minLength(6)]]
  });

  ngOnInit(): void {
    this.authService.initCsrf().subscribe({ error: () => void 0 });
  }

  fillDemo(acc: DemoAccount): void {
    this.form.patchValue({ username: acc.username, password: acc.password });
    this.errorMessage.set(null);
  }

  submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.loading.set(true);
    this.errorMessage.set(null);

    this.authService.login(this.form.getRawValue()).subscribe({
      next: () => {
        this.loading.set(false);
        this.router.navigate(['/dashboard']);
      },
      error: (err) => {
        this.loading.set(false);
        const detail = err?.error?.detail || 'Usuário ou senha inválidos.';
        this.errorMessage.set(detail);
      }
    });
  }
}
