import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormGroup, NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { ButtonModule } from 'primeng/button';
import { PasswordModule } from 'primeng/password';
import { finalize } from 'rxjs';
import { SessionService } from '@/core/service/session.service';
import { AuthCardComponent } from '@/shared/components/auth-card/auth-card.component';
import { fieldsMatchValidator } from '@/shared/validators/fields-match.validator';
import { PASSWORD_MAX_LENGTH, PASSWORD_MIN_LENGTH, passwordPolicyValidator } from '@/shared/validators/password-policy.validator';
import { ChangePasswordForm } from '../../models/change-password-form.model';
import { AuthService } from '../../service/auth.service';

@Component({
  selector: 'app-change-password-page',
  imports: [AuthCardComponent, ReactiveFormsModule, PasswordModule, ButtonModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './change-password-page.component.html',
})
export class ChangePasswordPageComponent {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly authService = inject(AuthService);
  private readonly session = inject(SessionService);
  private readonly router = inject(Router);

  protected readonly minLength = PASSWORD_MIN_LENGTH;
  protected readonly loading = signal(false);
  protected readonly mustChange = () => this.session.user()?.mustChangePassword === true;

  protected readonly form: FormGroup<ChangePasswordForm> = this.fb.group(
    {
      currentPassword: this.fb.control('', [Validators.required, Validators.maxLength(PASSWORD_MAX_LENGTH)]),
      newPassword: this.fb.control('', [Validators.required, passwordPolicyValidator]),
      confirmPassword: this.fb.control('', Validators.required),
    },
    { validators: fieldsMatchValidator('newPassword', 'confirmPassword') },
  );

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { currentPassword, newPassword } = this.form.getRawValue();
    this.loading.set(true);
    this.authService
      .changePassword({ currentPassword, newPassword })
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({
        next: () => void this.router.navigateByUrl('/home'),
        error: () => undefined, // surfaced by errorInterceptor
      });
  }
}
