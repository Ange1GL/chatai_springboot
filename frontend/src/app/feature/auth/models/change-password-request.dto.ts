/** Mirrors the backend ChangePasswordRequest record (the length limits live in password-policy.validator). */
export interface ChangePasswordRequestDto {
  currentPassword: string;
  newPassword: string;
}
