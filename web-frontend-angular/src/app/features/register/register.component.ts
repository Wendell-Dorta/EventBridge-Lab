import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../core/services/auth.service';

@Component({
  selector: 'app-register',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, RouterLink],
  template: `
    <div class="container py-5">
      <div class="row justify-content-center">
        <div class="col-md-7 col-lg-5">
          <div class="card shadow-sm border-0">
            <div class="card-body p-4">
              <h1 class="h4 fw-bold mb-1">Criar Conta</h1>
              <p class="text-muted small mb-4">
                Cadastro com perfil <code>OPERATOR</code> (menor privilégio) e escopo isolado.
              </p>

              @if (errorMessage()) {
                <div class="alert alert-danger py-2 small" role="alert">
                  {{ errorMessage() }}
                </div>
              }

              <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
                <div class="mb-3">
                  <label for="reg-username" class="form-label fw-semibold">Usuário</label>
                  <input
                    id="reg-username"
                    type="text"
                    class="form-control"
                    formControlName="username"
                    autocomplete="username"
                    [class.is-invalid]="form.controls.username.touched && form.controls.username.invalid"
                  />
                  <div class="invalid-feedback">3 a 40 caracteres (letras, números, ponto, traço ou sublinhado).</div>
                </div>

                <div class="mb-3">
                  <label for="reg-email" class="form-label fw-semibold">E-mail</label>
                  <input
                    id="reg-email"
                    type="email"
                    class="form-control"
                    formControlName="email"
                    autocomplete="email"
                    [class.is-invalid]="form.controls.email.touched && form.controls.email.invalid"
                  />
                  <div class="invalid-feedback">Informe um e-mail válido.</div>
                </div>

                <div class="mb-3">
                  <label for="reg-password" class="form-label fw-semibold">Senha Forte</label>
                  <input
                    id="reg-password"
                    type="password"
                    class="form-control"
                    formControlName="password"
                    autocomplete="new-password"
                    [class.is-invalid]="form.controls.password.touched && form.controls.password.invalid"
                  />
                  <div class="form-text small">
                    Mínimo 10 caracteres, incluindo maiúscula, minúscula, número e símbolo.
                  </div>
                </div>

                <div class="form-check mb-4">
                  <input
                    id="reg-lgpd"
                    type="checkbox"
                    class="form-check-input"
                    formControlName="lgpdConsentAccepted"
                    [class.is-invalid]="form.controls.lgpdConsentAccepted.touched && form.controls.lgpdConsentAccepted.invalid"
                  />
                  <label for="reg-lgpd" class="form-check-label small">
                    Concordo com o tratamento dos meus dados pessoais neste sistema conforme a LGPD (com direito a exportação e anonimização).
                  </label>
                </div>

                <button type="submit" class="btn btn-primary w-100" [disabled]="loading()">
                  {{ loading() ? 'Criando conta...' : 'Registrar' }}
                </button>
              </form>

              <hr class="my-4" />

              <div class="d-flex justify-content-between align-items-center small">
                <span class="text-muted">Já possui conta?</span>
                <a routerLink="/login" class="fw-semibold text-decoration-none">Voltar para login</a>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  `
})
export class RegisterComponent implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);

  readonly loading = signal(false);
  readonly errorMessage = signal<string | null>(null);

  readonly form = this.fb.nonNullable.group({
    username: ['', [Validators.required, Validators.minLength(3), Validators.maxLength(40), Validators.pattern(/^[a-zA-Z0-9._-]+$/)]],
    email: ['', [Validators.required, Validators.email]],
    password: [
      '',
      [
        Validators.required,
        Validators.pattern(/^(?=.*[a-z])(?=.*[A-Z])(?=.*\d)(?=.*[^A-Za-z0-9]).{10,72}$/)
      ]
    ],
    lgpdConsentAccepted: [false, [Validators.requiredTrue]]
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

    this.authService.register(this.form.getRawValue()).subscribe({
      next: () => {
        this.loading.set(false);
        this.router.navigate(['/orders']);
      },
      error: (err) => {
        this.loading.set(false);
        this.errorMessage.set(err?.error?.detail || 'Falha ao cadastrar usuário.');
      }
    });
  }
}
