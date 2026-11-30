import { PASSWORD_MIN_LENGTH } from '../validators/password-policy.validator';
import { generateTemporaryPassword } from './temporary-password.util';

describe('generateTemporaryPassword', () => {
  it('meets the password policy and avoids look-alike characters', () => {
    for (let i = 0; i < 50; i++) {
      const password = generateTemporaryPassword();
      expect(password.length).toBeGreaterThanOrEqual(PASSWORD_MIN_LENGTH);
      expect(password).toMatch(/^[A-HJ-NP-Za-km-z2-9]+$/);
    }
  });

  it('is different every time', () => {
    expect(generateTemporaryPassword()).not.toBe(generateTemporaryPassword());
  });

  it('maps every random value onto the alphabet', () => {
    const password = generateTemporaryPassword((size) => new Uint32Array(size).fill(4_294_967_295));
    expect(password).toMatch(/^[A-HJ-NP-Za-km-z2-9]{16}$/);
  });
});
