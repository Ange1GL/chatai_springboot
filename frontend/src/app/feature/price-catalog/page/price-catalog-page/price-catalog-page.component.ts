import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, linkedSignal, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable, finalize } from 'rxjs';
import { MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { SkeletonModule } from 'primeng/skeleton';
import { ConfirmDialogComponent } from '@/shared/components/confirm-dialog/confirm-dialog.component';
import { PriceServiceCardComponent } from '../../components/price-service-card/price-service-card.component';
import { PriceServiceFormDialogComponent } from '../../components/price-service-form-dialog/price-service-form-dialog.component';
import { ServiceDto, ServiceFormValue } from '../../models/price-catalog.dto';
import { PriceCatalogService } from '../../service/price-catalog.service';

const SKELETON_ROWS = [0, 1, 2, 3];
const TOAST_LIFE_MS = 3000;

@Component({
  selector: 'app-price-catalog-page',
  imports: [ButtonModule, SkeletonModule, ConfirmDialogComponent, PriceServiceCardComponent, PriceServiceFormDialogComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './price-catalog-page.component.html',
})
export class PriceCatalogPageComponent {
  private readonly catalog = inject(PriceCatalogService);
  private readonly messages = inject(MessageService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly skeletonRows = SKELETON_ROWS;

  protected readonly formVisible = signal(false);
  protected readonly deactivateVisible = signal(false);
  /** Service being edited or deactivated; `null` while creating. */
  protected readonly target = signal<ServiceDto | null>(null);
  protected readonly saving = signal(false);
  protected readonly busyId = signal<number | null>(null);

  private readonly resource = rxResource({ stream: () => this.catalog.list() });

  /** Keeps the last good list on screen while a reload is in flight, avoiding skeleton flicker. */
  private readonly items = linkedSignal<ServiceDto[] | undefined, ServiceDto[] | undefined>({
    source: () => (this.resource.hasValue() ? this.resource.value() : undefined),
    computation: (value, previous) => value ?? previous?.value,
  });

  protected readonly loading = this.resource.isLoading;
  protected readonly failed = computed(() => this.resource.error() !== undefined);
  protected readonly services = computed(() => this.items() ?? []);
  protected readonly totalLabel = computed(() => {
    const total = this.services().length;
    return total === 1 ? '1 servicio' : `${total} servicios`;
  });
  protected readonly deactivateMessage = computed(
    () =>
      `¿Desactivar "${this.target()?.name ?? 'este servicio'}"? Los clientes ya no lo verán para reservar; las citas existentes se conservan y puedes activarlo de nuevo.`,
  );

  protected reload(): void {
    this.resource.reload();
  }

  protected openCreate(): void {
    this.target.set(null);
    this.formVisible.set(true);
  }

  protected openEdit(service: ServiceDto): void {
    this.target.set(service);
    this.formVisible.set(true);
  }

  protected save(value: ServiceFormValue): void {
    const editing = this.target();
    const call = editing
      ? this.catalog.update(editing.id, { name: value.name, price: value.price, durationMinutes: value.durationMinutes })
      : this.catalog.create(value);
    this.run(call, (busy) => this.saving.set(busy), this.formVisible, `${value.name} ${editing ? 'actualizado' : 'creado'}`);
  }

  /** Deactivating asks first (customers stop seeing it); activating is immediate. */
  protected toggle(service: ServiceDto): void {
    this.target.set(service);
    if (service.active) {
      this.deactivateVisible.set(true);
    } else {
      this.setActive(service, true);
    }
  }

  protected deactivate(): void {
    const service = this.target();
    if (service) {
      this.setActive(service, false);
    }
  }

  private setActive(service: ServiceDto, active: boolean): void {
    if (this.busyId() !== null) {
      return;
    }
    this.run(
      this.catalog.update(service.id, { active }),
      (busy) => this.busyId.set(busy ? service.id : null),
      this.deactivateVisible,
      `${service.name} ${active ? 'activado' : 'desactivado'}`,
    );
  }

  private run(request: Observable<unknown>, setBusy: (busy: boolean) => void, dialog: { set(open: boolean): void }, message: string): void {
    setBusy(true);
    request
      .pipe(
        finalize(() => setBusy(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          dialog.set(false);
          this.messages.add({ severity: 'success', summary: 'Listo', detail: message, life: TOAST_LIFE_MS });
          this.reload();
        },
        // errorInterceptor already shows the toast; keep the dialog open so the user can retry.
        error: () => undefined,
      });
  }
}
