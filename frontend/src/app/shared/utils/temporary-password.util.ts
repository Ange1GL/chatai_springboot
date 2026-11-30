import { PASSWORD_MIN_LENGTH } from '../validators/password-policy.validator';

/** No look-alikes (0/O, 1/l/I): the superadmin reads or dictates this password to the user. */
const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789';
const TEMPORARY_PASSWORD_LENGTH = 16;

/** A random temporary password that meets the policy; it only lives until the user picks their own. */
export const generateTemporaryPassword = (random: (size: number) => Uint32Array = randomValues): string => {
  const length = Math.max(TEMPORARY_PASSWORD_LENGTH, PASSWORD_MIN_LENGTH);
  return Array.from(random(length), (value) => ALPHABET.charAt(value % ALPHABET.length)).join('');
};

function randomValues(size: number): Uint32Array {
  return crypto.getRandomValues(new Uint32Array(size));
}
