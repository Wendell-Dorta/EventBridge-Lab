import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../core/services/auth.service';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, RouterLink],
  template: `
    <div class="container py-5">
      <div class="row justify-content-center">
        <div class="col-md-6 col-lg-5">
          <div class="card shadow-sm border-0">
            <div class="card-body p-4">
              <h1 class="h4 fw-bold mb-1">EventBridge Lab</h1>
              <p class="text-muted small mb-4">
                Autenticação com cookie <code>HttpOnly</code>, rotação de refresh token, lockout e CSRF.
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
                  <div class="invalid-feedback">Informe a senha.</div>
                </div>

                <button type="submit" class="btn btn-primary w-100" [disabled]="loading()">
                  {{ loading() ? 'Autenticando...' : 'Entrar' }}
                </button>
              </form>

              <hr class="my-4" />

              <div class="d-flex justify-content-between align-items-center small">
                <span class="text-muted">Novo por aqui?</span>
                <a routerLink="/register" class="fw-semibold text-decoration-none">Criar conta (LGPD)</a>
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

  readonly form = this.fb.nonNullable.group({
    username: ['', [Validators.required, Validators.minLength(3)]],
    password: ['', [Validators.required, Validators.minLength(6)]]
  });

  ngOnInit(): void {
    this.authService.initCsrf().subscribe({ error: () => void 0 });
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
        this.router.navigate(['/orders']);
      },
      error: (err) => {
        this.loading.set(false);
        const detail = err?.error?.detail || 'Usuário ou senha inválidos.';
        this.errorMessage.set(detail);
      }
    });
  }
}
