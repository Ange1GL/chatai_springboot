import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { finalize } from 'rxjs';
import { MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { SkeletonModule } from 'primeng/skeleton';
import { TimeBlockDto } from '@/shared/models/schedule.dto';
import { toWallClock } from '@/shared/utils/shop-time.util';
import { CreateTimeBlockRequestDto } from '../../models/settings.dto';
import { SettingsService } from '../../service/settings.service';
import { BlockDialogComponent } from '../block-dialog/block-dialog.component';

const SKELETON_ROWS = [0, 1];
const TOAST_LIFE_MS = 3000;
const WARNING_TOAST_LIFE_MS = 8000;
const LOCALE = 'es-MX';
const BLOCK_FORMAT: Intl.DateTimeFormatOptions = { weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit', hour12: false };

/** Manual blocks (vacation, an emergency): list, create and remove. */
@Component({
  selector: 'app-blocks-section',
  imports: [ButtonModule, SkeletonModule, BlockDialogComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './blocks-section.component.html',
})
export class BlocksSectionComponent implements OnInit {
  private readonly settings = inject(SettingsService);
  private readonly messages = inject(MessageService);
  private readonly destroyRef = inject(DestroyRef);

  /** The shop's IANA zone: the blocks are read and typed in its clock. */
  readonly timeZone = input.required<string>();

  protected readonly skeletonRows = SKELETON_ROWS;
  protected readonly blocks = signal<TimeBlockDto[]>([]);
  protected readonly nextCursor = signal<string | null>(null);
  protected readonly loading = signal(false);
  protected readonly failed = signal(false);
  protected readonly dialogVisible = signal(false);
  protected readonly saving = signal(false);
  protected readonly removingId = signal<number | null>(null);
  protected readonly hasMore = computed(() => this.nextCursor() !== null);

  private readonly format = computed(() => new Intl.DateTimeFormat(LOCALE, BLOCK_FORMAT));

  ngOnInit(): void {
    this.load(false);
  }

  protected loadMore(): void {
    this.load(true);
  }

  protected reload(): void {
    this.load(false);
  }

  protected label(instant: string): string {
    return this.format().format(toWallClock(instant, this.timeZone()));
  }

  protected create(request: CreateTimeBlockRequestDto): void {
    this.saving.set(true);
    this.settings
      .createBlock(request)
      .pipe(
        finalize(() => this.saving.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: (created) => {
          this.dialogVisible.set(false);
          const affected = created.affectedAppointments.length;
          this.messages.add(
            affected > 0
              ? {
                  severity: 'warn',
                  summary: 'Bloqueo creado',
                  detail: `Hay ${affected} ${affected === 1 ? 'cita' : 'citas'} dentro de ese lapso. Cancélalas desde el calendario si no podrás atenderlas.`,
                  life: WARNING_TOAST_LIFE_MS,
                }
              : { severity: 'success', summary: 'Listo', detail: 'Bloqueo creado', life: TOAST_LIFE_MS },
          );
          this.reload();
        },
        // errorInterceptor already shows the toast; keep the dialog open so the user can retry.
        error: () => undefined,
      });
  }

  protected remove(block: TimeBlockDto): void {
    if (this.removingId() !== null) {
      return;
    }
    this.removingId.set(block.id);
    this.settings
      .removeBlock(block.id)
      .pipe(
        finalize(() => this.removingId.set(null)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          this.messages.add({ severity: 'success', summary: 'Listo', detail: 'Bloqueo quitado', life: TOAST_LIFE_MS });
          this.reload();
        },
        error: () => undefined,
      });
  }

  private load(append: boolean): void {
    this.loading.set(true);
    this.failed.set(false);
    this.settings
      .blocks(append ? this.nextCursor() : null)
      .pipe(
        finalize(() => this.loading.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: (page) => {
          this.blocks.update((current) => (append ? [...current, ...page.items] : page.items));
          this.nextCursor.set(page.nextCursor);
        },
        error: () => this.failed.set(true),
      });
  }
}
