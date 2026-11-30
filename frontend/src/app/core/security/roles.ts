/** Roles of the backend `UserRole` enum. SUPERADMIN inherits everything ADMIN can do. */
export const ROLES = {
  ADMIN: 'ADMIN',
  SUPERADMIN: 'SUPERADMIN',
} as const;

export type Role = (typeof ROLES)[keyof typeof ROLES];

/** True when `role` is SUPERADMIN or one of `required` (an empty `required` means any signed-in role). A UI hint only: the backend enforces it. */
export function hasAnyRole(role: Role | null | undefined, required: readonly Role[]): boolean {
  if (!role) {
    return false;
  }
  return required.length === 0 || role === ROLES.SUPERADMIN || required.includes(role);
}
