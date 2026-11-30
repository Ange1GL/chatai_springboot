import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { finalize } from 'rxjs';
import { MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { SkeletonModule } from 'primeng/skeleton';
import { SessionService } from '@/core/service/session.service';
import { ConfirmDialogComponent } from '@/shared/components/confirm-dialog/confirm-dialog.component';
import { ResetPasswordDialogComponent } from '../../components/reset-password-dialog/reset-password-dialog.component';
import { UserCardComponent } from '../../components/user-card/user-card.component';
import { UserFormDialogComponent } from '../../components/user-form-dialog/user-form-dialog.component';
import { UserDto, UserFormValue } from '../../models/user.dto';
import { UsersService } from '../../service/users.service';

const SKELETON_ROWS = [0, 1, 2];
const TOAST_LIFE_MS = 3000;

@Component({
  selector: 'app-users-page',
  imports: [ButtonModule, SkeletonModule, ConfirmDialogComponent, UserCardComponent, UserFormDialogComponent, ResetPasswordDialogComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './users-page.component.html',
})
export class UsersPageComponent implements OnInit {
  private readonly usersService = inject(UsersService);
  private readonly session = inject(SessionService);
  private readonly messages = inject(MessageService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly skeletonRows = SKELETON_ROWS;

  protected readonly users = signal<UserDto[]>([]);
  protected readonly nextCursor = signal<string | null>(null);
  protected readonly loading = signal(false);
  protected readonly failed = signal(false);

  protected readonly formVisible = signal(false);
  protected readonly resetVisible = signal(false);
  protected readonly toggleVisible = signal(false);
  protected readonly target = signal<UserDto | null>(null);
  protected readonly saving = signal(false);
  protected readonly busyId = signal<number | null>(null);
  protected readonly resetApplied = signal(false);

  protected readonly selfId = computed(() => this.session.user()?.id ?? null);
  protected readonly targetIsSelf = computed(() => this.target() !== null && this.target()?.id === this.selfId());
  protected readonly hasMore = computed(() => this.nextCursor() !== null);
  protected readonly toggleMessage = computed(() => {
    const user = this.target();
    return user?.active
      ? `${user.fullName} ya no podrá entrar y se cerrarán sus sesiones. Puedes activarlo de nuevo cuando quieras.`
      : `${user?.fullName ?? 'Este usuario'} podrá entrar de nuevo con su contraseña.`;
  });

  ngOnInit(): void {
    this.load(false);
  }

  protected reload(): void {
    this.load(false);
  }

  protected loadMore(): void {
    this.load(true);
  }

  protected askCreate(): void {
    this.target.set(null);
    this.formVisible.set(true);
  }

  protected askEdit(user: UserDto): void {
    this.target.set(user);
    this.formVisible.set(true);
  }

  protected askReset(user: UserDto): void {
    this.target.set(user);
    this.resetApplied.set(false);
    this.resetVisible.set(true);
  }

  protected askToggle(user: UserDto): void {
    this.target.set(user);
    this.toggleVisible.set(true);
  }

  protected save(value: UserFormValue): void {
    const user = this.target();
    if (this.saving()) {
      return;
    }
    const call = user
      ? this.usersService.update(user.id, { fullName: value.fullName, ...(user.id === this.selfId() ? {} : { role: value.role }) })
      : this.usersService.create(value);
    this.saving.set(true);
    call
      .pipe(
        finalize(() => this.saving.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: (saved) => {
          this.formVisible.set(false);
          this.toast(user ? `${saved.fullName} actualizado` : `${saved.fullName} creado`);
          this.reload();
        },
        // errorInterceptor already shows the toast; keep the dialog open so it can be fixed.
        error: () => undefined,
      });
  }

  protected resetPassword(temporaryPassword: string): void {
    const user = this.target();
    if (!user || this.saving()) {
      return;
    }
    this.saving.set(true);
    this.usersService
      .resetPassword(user.id, temporaryPassword)
      .pipe(
        finalize(() => this.saving.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          this.resetApplied.set(true);
          this.reload();
        },
        error: () => undefined,
      });
  }

  protected toggleActive(): void {
    const user = this.target();
    if (!user || this.busyId() !== null) {
      return;
    }
    this.busyId.set(user.id);
    this.usersService
      .update(user.id, { active: !user.active })
      .pipe(
        finalize(() => this.busyId.set(null)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: (saved) => {
          this.toggleVisible.set(false);
          this.toast(saved.active ? `${saved.fullName} activado` : `${saved.fullName} desactivado`);
          this.reload();
        },
        error: () => undefined,
      });
  }

  private load(append: boolean): void {
    const cursor = append ? this.nextCursor() : null;
    this.loading.set(true);
    this.failed.set(false);
    this.usersService
      .list(cursor)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (page) => {
          this.users.update((current) => (append ? [...current, ...page.items] : page.items));
          this.nextCursor.set(page.nextCursor);
          this.loading.set(false);
        },
        error: () => {
          this.failed.set(true);
          this.loading.set(false);
        },
      });
  }

  private toast(detail: string): void {
    this.messages.add({ severity: 'success', summary: 'Listo', detail, life: TOAST_LIFE_MS });
  }
}
