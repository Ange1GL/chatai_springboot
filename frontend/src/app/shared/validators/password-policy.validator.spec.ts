import { FormControl } from '@angular/forms';
import { PASSWORD_MAX_LENGTH, PASSWORD_MIN_LENGTH, passwordPolicyValidator } from './password-policy.validator';

function validate(value: string) {
  return passwordPolicyValidator(new FormControl<string>(value, { nonNullable: true }));
}

describe('passwordPolicyValidator', () => {
  it('accepts a password of valid length', () => {
    expect(validate('a'.repeat(PASSWORD_MIN_LENGTH))).toBeNull();
    expect(validate('a'.repeat(PASSWORD_MAX_LENGTH))).toBeNull();
  });

  it('leaves empty values to the required validator', () => {
    expect(validate('')).toBeNull();
  });

  it('rejects passwords shorter than the minimum', () => {
    expect(validate('a'.repeat(PASSWORD_MIN_LENGTH - 1))).toEqual({ passwordTooShort: true });
  });

  it('rejects passwords longer than the maximum', () => {
    expect(validate('a'.repeat(PASSWORD_MAX_LENGTH + 1))).toEqual({ passwordTooLong: true });
  });
});
