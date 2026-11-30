import { hasAnyRole, ROLES } from './roles';

describe('hasAnyRole', () => {
  it('lets SUPERADMIN through everything (it inherits ADMIN)', () => {
    expect(hasAnyRole(ROLES.SUPERADMIN, [ROLES.ADMIN])).toBe(true);
    expect(hasAnyRole(ROLES.SUPERADMIN, [ROLES.SUPERADMIN])).toBe(true);
  });

  it('lets ADMIN through ADMIN routes only', () => {
    expect(hasAnyRole(ROLES.ADMIN, [ROLES.ADMIN])).toBe(true);
    expect(hasAnyRole(ROLES.ADMIN, [ROLES.SUPERADMIN])).toBe(false);
  });

  it('treats an empty requirement as any signed-in role', () => {
    expect(hasAnyRole(ROLES.ADMIN, [])).toBe(true);
    expect(hasAnyRole(null, [])).toBe(false);
  });
});
