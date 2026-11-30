import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, finalize, map } from 'rxjs';
import { MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { SkeletonModule } from 'primeng/skeleton';
import { ConfirmDialogComponent } from '@/shared/components/confirm-dialog/confirm-dialog.component';
import { BlacklistDialogComponent } from '../../components/blacklist-dialog/blacklist-dialog.component';
import { CustomerCardComponent } from '../../components/customer-card/customer-card.component';
import { CustomerFiltersComponent } from '../../components/customer-filters/customer-filters.component';
import { CustomerRow } from '../../models/customer.dto';
import { BlacklistFilter, CustomerQuery, INITIAL_QUERY, fromBlockedEntry, fromCustomer } from '../../models/customer-query.model';
import { CustomersService } from '../../service/customers.service';

const SKELETON_ROWS = [0, 1, 2, 3];
const TOAST_LIFE_MS = 3000;

interface RowsPage {
  rows: CustomerRow[];
  nextCursor: string | null;
}

@Component({
  selector: 'app-customers-page',
  imports: [ButtonModule, SkeletonModule, ConfirmDialogComponent, BlacklistDialogComponent, CustomerCardComponent, CustomerFiltersComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './customers-page.component.html',
})
export class CustomersPageComponent implements OnInit {
  private readonly customersService = inject(CustomersService);
  private readonly messages = inject(MessageService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly skeletonRows = SKELETON_ROWS;

  protected readonly query = signal<CustomerQuery>(INITIAL_QUERY);
  protected readonly rows = signal<CustomerRow[]>([]);
  protected readonly nextCursor = signal<string | null>(null);
  protected readonly loading = signal(false);
  protected readonly failed = signal(false);

  protected readonly blockVisible = signal(false);
  protected readonly unblockVisible = signal(false);
  protected readonly anonymizeVisible = signal(false);
  protected readonly target = signal<CustomerRow | null>(null);
  protected readonly busyKey = signal<string | null>(null);

  protected readonly hasMore = computed(() => this.nextCursor() !== null);
  protected readonly hasFilters = computed(() => this.query().search !== '' || this.query().mode !== 'all');
  protected readonly unblockMessage = computed(
    () => `¿Quitar a ${this.target()?.name ?? 'este cliente'} de la lista negra? Podrá volver a reservar citas.`,
  );
  protected readonly anonymizeMessage = computed(
    () =>
      `Se borrarán el nombre, el teléfono y los chats de ${this.target()?.name ?? 'este cliente'}. Su historial de citas se conserva sin datos personales. No se puede deshacer.`,
  );

  /** Responses of an older query are ignored: only the latest request may fill the list. */
  private requestId = 0;

  ngOnInit(): void {
    this.load(false);
  }

  protected setSearch(search: string): void {
    this.query.update((query) => ({ ...query, search }));
    this.load(false);
  }

  protected setMode(mode: BlacklistFilter): void {
    this.query.update((query) => ({ ...query, mode, search: '' }));
    this.load(false);
  }

  protected loadMore(): void {
    this.load(true);
  }

  protected reload(): void {
    this.load(false);
  }

  protected askBlock(customer: CustomerRow): void {
    this.target.set(customer);
    this.blockVisible.set(true);
  }

  protected askUnblock(customer: CustomerRow): void {
    this.target.set(customer);
    this.unblockVisible.set(true);
  }

  protected askAnonymize(customer: CustomerRow): void {
    this.target.set(customer);
    this.anonymizeVisible.set(true);
  }

  protected block(reason: string): void {
    this.mutate(
      (customer) => this.customersService.block({ phone: customer.phone, name: customer.name, reason }).pipe(map(() => undefined)),
      this.blockVisible,
      (name) => `${name} agregado a la lista negra`,
    );
  }

  protected unblock(): void {
    this.mutate(
      (customer) => (customer.blockId === null ? null : this.customersService.unblock(customer.blockId)),
      this.unblockVisible,
      (name) => `${name} quitado de la lista negra`,
    );
  }

  protected anonymize(): void {
    this.mutate(
      (customer) => (customer.customerId === null ? null : this.customersService.anonymize(customer.customerId).pipe(map(() => undefined))),
      this.anonymizeVisible,
      () => 'Datos personales borrados',
    );
  }

  private load(append: boolean): void {
    const { search, mode } = this.query();
    const cursor = append ? this.nextCursor() : null;
    const id = ++this.requestId;
    this.loading.set(true);
    this.failed.set(false);
    this.fetch(mode, search, cursor)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (page) => {
          if (id !== this.requestId) {
            return;
          }
          this.rows.update((current) => (append ? [...current, ...page.rows] : page.rows));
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

  private fetch(mode: BlacklistFilter, search: string, cursor: string | null): Observable<RowsPage> {
    return mode === 'blacklisted'
      ? this.customersService.blocked(cursor).pipe(map((page) => ({ rows: page.items.map(fromBlockedEntry), nextCursor: page.nextCursor })))
      : this.customersService.list(search, cursor).pipe(map((page) => ({ rows: page.items.map(fromCustomer), nextCursor: page.nextCursor })));
  }

  private mutate(
    request: (customer: CustomerRow) => Observable<void> | null,
    dialog: { set(open: boolean): void },
    successMessage: (name: string) => string,
  ): void {
    const customer = this.target();
    const call = customer ? request(customer) : null;
    if (!customer || !call || this.busyKey() !== null) {
      return;
    }
    this.busyKey.set(customer.key);
    call
      .pipe(
        finalize(() => this.busyKey.set(null)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          dialog.set(false);
          this.messages.add({ severity: 'success', summary: 'Listo', detail: successMessage(customer.name), life: TOAST_LIFE_MS });
          this.reload();
        },
        // errorInterceptor already shows the toast; keep the dialog open so the user can retry.
        error: () => undefined,
      });
  }
}
