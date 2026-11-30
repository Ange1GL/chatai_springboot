import { Role } from '../security/roles';

/** Mirrors the backend UserResponse record (the part the panel needs). */
export interface AuthUserDto {
  id: number;
  email: string;
  fullName: string;
  role: Role;
  active: boolean;
  /** True after the superadmin created or reset the account: the user must pick a new password before anything else. */
  mustChangePassword: boolean;
}

/** Mirrors the backend AuthResponse record: the tokens travel in HttpOnly cookies, never here. */
export interface AuthResponseDto {
  expiresIn: number;
  user: AuthUserDto;
}
