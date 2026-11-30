import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ButtonModule } from 'primeng/button';
import { SelectModule } from 'primeng/select';
import { AuditEntryDto, AuditKind } from '../../models/system.dto';
import { SystemService } from '../../service/system.service';

interface FilterOption {
  label: string;
  value: string | null;
}

const ALL: FilterOption = { label: 'Todos', value: null };

const AUTH_EVENTS = [
  'LOGIN_SUCCESS',
  'LOGIN_FAILED',
  'LOGIN_LOCKED',
  'LOGOUT',
  'TOKEN_REFRESHED',
  'TOKEN_REUSE_DETECTED',
  'PASSWORD_CHANGED',
  'USER_CREATED',
  'USER_UPDATED',
  'USER_DISABLED',
  'USER_ENABLED',
  'ROLE_CHANGED',
];
const BLACKLIST_ACTIONS = ['ADD', 'REMOVE'];

const FILTERS: Record<AuditKind, FilterOption[]> = {
  auth: [ALL, ...AUTH_EVENTS.map((value) => ({ label: value, value }))],
  blacklist: [ALL, ...BLACKLIST_ACTIONS.map((value) => ({ label: value, value }))],
};

const KINDS: { kind: AuditKind; label: string }[] = [
  { kind: 'auth', label: 'Accesos' },
  { kind: 'blacklist', label: 'Lista negra' },
];

/** Read-only trail of sign-ins and user changes, or of blacklist additions and removals. */
@Component({
  selector: 'app-audit-section',
  imports: [DatePipe, FormsModule, ButtonModule, SelectModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './audit-section.component.html',
})
export class AuditSectionComponent implements OnInit {
  private readonly system = inject(SystemService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly kinds = KINDS;
  protected readonly kind = signal<AuditKind>('auth');
  protected readonly filter = signal<string | null>(null);
  protected readonly entries = signal<AuditEntryDto[]>([]);
  protected readonly nextCursor = signal<string | null>(null);
  protected readonly loading = signal(false);
  protected readonly failed = signal(false);

  protected readonly options = computed(() => FILTERS[this.kind()]);
  protected readonly hasMore = computed(() => this.nextCursor() !== null);

  /** Responses of an older query are ignored: only the latest request may fill the list. */
  private requestId = 0;

  ngOnInit(): void {
    this.load(false);
  }

  protected selectKind(kind: AuditKind): void {
    if (kind === this.kind()) {
      return;
    }
    this.kind.set(kind);
    this.filter.set(null);
    this.load(false);
  }

  protected selectFilter(filter: string | null): void {
    this.filter.set(filter);
    this.load(false);
  }

  protected reload(): void {
    this.load(false);
  }

  protected loadMore(): void {
    this.load(true);
  }

  protected who(entry: AuditEntryDto): string {
    return entry.subject ?? (entry.userId !== null ? `usuario ${entry.userId}` : '—');
  }

  private load(append: boolean): void {
    const cursor = append ? this.nextCursor() : null;
    const id = ++this.requestId;
    this.loading.set(true);
    this.failed.set(false);
    this.system
      .audit(this.kind(), this.filter(), cursor)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (page) => {
          if (id !== this.requestId) {
            return;
          }
          this.entries.update((current) => (append ? [...current, ...page.items] : page.items));
          this.nextCursor.set(page.nextCursor);
          this.loading.set(false);
        },
        error: () => {
          if (id === this.requestId) {
            this.failed.set(true);
            this.loading.set(false);
          }
        },
      });
  }
}
