import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, linkedSignal, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, finalize } from 'rxjs';
import { MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { SkeletonModule } from 'primeng/skeleton';
import { DayHoursDto } from '@/shared/models/schedule.dto';
import { UpsertHoursRequestDto } from '../../models/settings.dto';
import { SettingsService } from '../../service/settings.service';
import { buildWeekRows, DayRow } from '../../utils/hours.util';
import { HoursDialogComponent } from '../hours-dialog/hours-dialog.component';

const SKELETON_ROWS = [0, 1, 2, 3, 4, 5, 6];
const TOAST_LIFE_MS = 3000;

/** The weekly opening hours: edit a day (with its break) or close it. */
@Component({
  selector: 'app-hours-section',
  imports: [ButtonModule, SkeletonModule, HoursDialogComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './hours-section.component.html',
})
export class HoursSectionComponent {
  private readonly settings = inject(SettingsService);
  private readonly messages = inject(MessageService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly skeletonRows = SKELETON_ROWS;
  protected readonly dialogVisible = signal(false);
  protected readonly target = signal<DayRow | null>(null);
  protected readonly saving = signal(false);
  protected readonly closingWeekday = signal<number | null>(null);

  private readonly resource = rxResource({ stream: () => this.settings.hours() });

  /** Keeps the last good week on screen while a reload is in flight. */
  private readonly hours = linkedSignal<DayHoursDto[] | undefined, DayHoursDto[] | undefined>({
    source: () => (this.resource.hasValue() ? this.resource.value() : undefined),
    computation: (value, previous) => value ?? previous?.value,
  });

  protected readonly loading = this.resource.isLoading;
  protected readonly failed = computed(() => this.resource.error() !== undefined);
  protected readonly rows = computed(() => {
    const hours = this.hours();
    return hours ? buildWeekRows(hours) : [];
  });

  protected reload(): void {
    this.resource.reload();
  }

  protected edit(day: DayRow): void {
    this.target.set(day);
    this.dialogVisible.set(true);
  }

  protected save(request: UpsertHoursRequestDto): void {
    const day = this.target();
    if (day) {
      this.run(this.settings.setHours(day.weekday, request), (busy) => this.saving.set(busy), `Horario del ${day.name.toLowerCase()} guardado`, true);
    }
  }

  protected close(day: DayRow): void {
    if (this.closingWeekday() === null) {
      this.run(this.settings.closeDay(day.weekday), (busy) => this.closingWeekday.set(busy ? day.weekday : null), `${day.name} cerrado`, false);
    }
  }

  private run(request: Observable<unknown>, setBusy: (busy: boolean) => void, message: string, closeDialog: boolean): void {
    setBusy(true);
    request
      .pipe(
        finalize(() => setBusy(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          if (closeDialog) {
            this.dialogVisible.set(false);
          }
          this.messages.add({ severity: 'success', summary: 'Listo', detail: message, life: TOAST_LIFE_MS });
          this.reload();
        },
        // errorInterceptor already shows the toast; keep the dialog open so the user can retry.
        error: () => undefined,
      });
  }
}
