import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { ButtonModule } from 'primeng/button';
import { ROLES } from '@/core/security/roles';
import { UserDto } from '../../models/user.dto';

const INITIALS_COUNT = 2;

@Component({
  selector: 'app-user-card',
  imports: [ButtonModule, DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './user-card.component.html',
})
export class UserCardComponent {
  readonly user = input.required<UserDto>();
  /** The signed-in user: they cannot switch themselves off from here. */
  readonly isSelf = input(false);
  readonly busy = input(false);
  readonly editRequested = output<UserDto>();
  readonly toggleRequested = output<UserDto>();
  readonly resetRequested = output<UserDto>();

  protected readonly roleLabel = computed(() => (this.user().role === ROLES.SUPERADMIN ? 'Superadmin' : 'Administrador'));
  protected readonly initials = computed(() =>
    this.user()
      .fullName.split(/\s+/)
      .filter(Boolean)
      .slice(0, INITIALS_COUNT)
      .map((word) => word[0]?.toUpperCase())
      .join(''),
  );
}
