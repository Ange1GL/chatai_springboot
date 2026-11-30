import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';

/** Mirrors the backend ChangePasswordRequest / CreateUserRequest: 12 to 128 characters, no other rule. */
export const PASSWORD_MIN_LENGTH = 12;
export const PASSWORD_MAX_LENGTH = 128;

/** Empty values are left to `Validators.required` so the field shows a single, specific message. */
export const passwordPolicyValidator: ValidatorFn = (control: AbstractControl<string>): ValidationErrors | null => {
  const value = control.value;
  if (!value) {
    return null;
  }
  if (value.length < PASSWORD_MIN_LENGTH) {
    return { passwordTooShort: true };
  }
  if (value.length > PASSWORD_MAX_LENGTH) {
    return { passwordTooLong: true };
  }
  return null;
};
