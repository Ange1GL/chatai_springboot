import { hasValidPhoneDigits } from './appointment.dto';

describe('hasValidPhoneDigits', () => {
  it('counts only the digits, whatever the separators', () => {
    expect(hasValidPhoneDigits('+52 (55) 1234-5678')).toBe(true);
    expect(hasValidPhoneDigits('55 1234 5678')).toBe(true);
  });

  it('refuses fewer than 8 or more than 15 digits', () => {
    expect(hasValidPhoneDigits('123-456')).toBe(false);
    expect(hasValidPhoneDigits('1234567890123456')).toBe(false);
  });
});
