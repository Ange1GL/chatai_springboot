import { Role } from '@/core/security/roles';

/** Mirrors UserResponse: never a password. */
export interface UserDto {
  id: number;
  email: string;
  fullName: string;
  role: Role;
  active: boolean;
  mustChangePassword: boolean;
  lastLoginAt: string | null;
  createdAt: string;
}

/** Mirrors UserPageResponse. `nextCursor` is null on the last page. */
export interface UsersPageDto {
  items: UserDto[];
  nextCursor: string | null;
}

/** Mirrors CreateUserRequest: the user must change the temporary password on first sign-in. */
export interface CreateUserRequestDto {
  email: string;
  fullName: string;
  role: Role;
  temporaryPassword: string;
}

/** Mirrors UpdateUserRequest: only the fields sent change. */
export interface UpdateUserRequestDto {
  fullName?: string;
  role?: Role;
  active?: boolean;
}

/** Mirrors ResetPasswordRequest. */
export interface ResetPasswordRequestDto {
  temporaryPassword: string;
}

/** What the form emits: the email and the password only count when creating. */
export interface UserFormValue {
  email: string;
  fullName: string;
  role: Role;
  temporaryPassword: string;
}

export const EMAIL_MAX_LENGTH = 254;
export const FULL_NAME_MAX_LENGTH = 120;
export const USERS_PAGE_LIMIT = 20;
