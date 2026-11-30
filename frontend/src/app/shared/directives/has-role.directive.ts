import { Directive, TemplateRef, ViewContainerRef, effect, inject, input } from '@angular/core';
import { Role } from '@/core/security/roles';
import { SessionService } from '@/core/service/session.service';

/** Renders the host template only when the user holds any of the given roles (SUPERADMIN always does): `*appHasRole="[role]"`. */
@Directive({ selector: '[appHasRole]' })
export class HasRoleDirective {
  private readonly session = inject(SessionService);
  private readonly template = inject(TemplateRef<unknown>);
  private readonly container = inject(ViewContainerRef);

  readonly appHasRole = input.required<readonly Role[]>();

  constructor() {
    effect(() => {
      this.container.clear();
      if (this.session.hasAnyRole(this.appHasRole())) {
        this.container.createEmbeddedView(this.template);
      }
    });
  }
}
