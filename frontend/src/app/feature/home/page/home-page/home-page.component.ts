import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Role, ROLES } from '@/core/security/roles';
import { SessionService } from '@/core/service/session.service';

const TODAY_FORMAT = new Intl.DateTimeFormat('es-MX', { weekday: 'long', day: 'numeric', month: 'long' });

interface Shortcut {
  label: string;
  description: string;
  icon: string;
  path: string;
  roles?: readonly Role[];
}

interface UpcomingShortcut {
  label: string;
  icon: string;
}

const SHORTCUTS: Shortcut[] = [
  {
    label: 'Mi calendario',
    description: 'Revisa y administra tus citas del mes o la semana.',
    icon: 'pi-calendar',
    path: '/appointments',
  },
  {
    label: 'Clientes',
    description: 'Busca, agrega y administra la lista negra de tus clientes.',
    icon: 'pi-users',
    path: '/customers',
  },
  {
    label: 'Servicios y precios',
    description: 'Administra los servicios que ofreces y cuánto cobras.',
    icon: 'pi-tag',
    path: '/price-catalog',
  },
  {
    label: 'Usuarios',
    description: 'Da de alta usuarios y restablece contraseñas.',
    icon: 'pi-id-card',
    path: '/users',
    roles: [ROLES.SUPERADMIN],
  },
];

const UPCOMING_SHORTCUTS: UpcomingShortcut[] = [
  { label: 'Nueva cita', icon: 'pi-plus-circle' },
  { label: 'Ajustes', icon: 'pi-cog' },
];

@Component({
  selector: 'app-home-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './home-page.component.html',
})
export class HomePageComponent {
  protected readonly session = inject(SessionService);
  protected readonly shortcuts = computed(() =>
    SHORTCUTS.filter((shortcut) => this.session.hasAnyRole(shortcut.roles ?? [])),
  );
  protected readonly upcoming = UPCOMING_SHORTCUTS;
  protected readonly today = TODAY_FORMAT.format(new Date());
}
