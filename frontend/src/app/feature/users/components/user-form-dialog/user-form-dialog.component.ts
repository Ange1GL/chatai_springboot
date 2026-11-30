import { ChangeDetectionStrategy, Component, computed, effect, inject, input, model, output, untracked } from '@angular/core';
import { FormControl, FormGroup, NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ButtonModule } from 'primeng/button';
import { DialogModule } from 'primeng/dialog';
import { InputTextModule } from 'primeng/inputtext';
import { SelectModule } from 'primeng/select';
import { Role, ROLES } from '@/core/security/roles';
import { generateTemporaryPassword } from '@/shared/utils/temporary-password.util';
import { PASSWORD_MAX_LENGTH, PASSWORD_MIN_LENGTH, passwordPolicyValidator } from '@/shared/validators/password-policy.validator';
import { EMAIL_MAX_LENGTH, FULL_NAME_MAX_LENGTH, UserDto, UserFormValue } from '../../models/user.dto';

interface UserForm {
  email: FormControl<string>;
  fullName: FormControl<string>;
  role: FormControl<Role>;
  temporaryPassword: FormControl<string>;
}

interface RoleOption {
  label: string;
  value: Role;
}

const ROLE_OPTIONS: RoleOption[] = [
  { label: 'Administrador (el negocio)', value: ROLES.ADMIN },
  { label: 'Superadmin (administra la plataforma)', value: ROLES.SUPERADMIN },
];

/** Creates a user (with a temporary password) or edits the name and role of an existing one. */
@Component({
  selector: 'app-user-form-dialog',
  imports: [ReactiveFormsModule, DialogModule, ButtonModule, InputTextModule, SelectModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './user-form-dialog.component.html',
})
export class UserFormDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly visible = model(false);
  /** The user being edited, or null to create one. */
  readonly user = input<UserDto | null>(null);
  /** Editing yourself: the role stays as it is so you cannot lock yourself out. */
  readonly isSelf = input(false);
  readonly saving = input(false);
  readonly submitted = output<UserFormValue>();

  protected readonly roleOptions = ROLE_OPTIONS;
  protected readonly emailMaxLength = EMAIL_MAX_LENGTH;
  protected readonly nameMaxLength = FULL_NAME_MAX_LENGTH;
  protected readonly passwordMinLength = PASSWORD_MIN_LENGTH;
  protected readonly editing = computed(() => this.user() !== null);
  protected readonly header = computed(() => (this.editing() ? 'Editar usuario' : 'Nuevo usuario'));

  protected readonly form: FormGroup<UserForm> = this.fb.group({
    email: this.fb.control('', [Validators.required, Validators.email, Validators.maxLength(EMAIL_MAX_LENGTH)]),
    fullName: this.fb.control('', [Validators.required, Validators.maxLength(FULL_NAME_MAX_LENGTH)]),
    role: this.fb.control<Role>(ROLES.ADMIN, Validators.required),
    temporaryPassword: this.fb.control('', [Validators.required, passwordPolicyValidator, Validators.maxLength(PASSWORD_MAX_LENGTH)]),
  });

  constructor() {
    effect(() => {
      if (this.visible()) {
        const user = this.user();
        const isSelf = this.isSelf();
        untracked(() => this.prepare(user, isSelf));
      }
    });
  }

  protected generatePassword(): void {
    this.form.controls.temporaryPassword.setValue(generateTemporaryPassword());
    this.form.controls.temporaryPassword.markAsTouched();
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { email, fullName, role, temporaryPassword } = this.form.getRawValue();
    this.submitted.emit({ email: email.trim(), fullName: fullName.trim(), role, temporaryPassword });
  }

  private prepare(user: UserDto | null, isSelf: boolean): void {
    const { email, fullName, role, temporaryPassword } = this.form.controls;
    this.form.reset({ email: user?.email ?? '', fullName: user?.fullName ?? '', role: user?.role ?? ROLES.ADMIN, temporaryPassword: '' });
    this.setEnabled(email, user === null);
    this.setEnabled(temporaryPassword, user === null);
    this.setEnabled(role, !isSelf);
    fullName.enable();
  }

  private setEnabled(control: FormControl<unknown>, enabled: boolean): void {
    if (enabled) {
      control.enable();
    } else {
      control.disable();
    }
  }
}
