import { ChangeDetectionStrategy, Component, computed, effect, inject, input, model, output, untracked } from '@angular/core';
import { FormGroup, NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ButtonModule } from 'primeng/button';
import { DialogModule } from 'primeng/dialog';
import { InputNumberModule } from 'primeng/inputnumber';
import { InputTextModule } from 'primeng/inputtext';
import {
  CODE_PATTERN,
  DURATION_MAX,
  DURATION_MIN,
  NAME_MAX_LENGTH,
  PRICE_MAX,
  PRICE_MIN,
  ServiceDto,
  ServiceFormValue,
} from '../../models/price-catalog.dto';
import { PriceServiceForm } from '../../models/price-service-form.model';

/** Creates a service, or edits `service` when one is provided (its code cannot change). */
@Component({
  selector: 'app-price-service-form-dialog',
  imports: [ReactiveFormsModule, DialogModule, ButtonModule, InputTextModule, InputNumberModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './price-service-form-dialog.component.html',
})
export class PriceServiceFormDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly visible = model(false);
  /** Service being edited; `null` means create mode. */
  readonly service = input<ServiceDto | null>(null);
  readonly saving = input(false);
  readonly submitted = output<ServiceFormValue>();

  protected readonly nameMaxLength = NAME_MAX_LENGTH;
  protected readonly priceMin = PRICE_MIN;
  protected readonly priceMax = PRICE_MAX;
  protected readonly durationMin = DURATION_MIN;
  protected readonly durationMax = DURATION_MAX;
  protected readonly editing = computed(() => this.service() !== null);
  protected readonly header = computed(() => (this.editing() ? 'Editar servicio' : 'Nuevo servicio'));
  protected readonly form: FormGroup<PriceServiceForm> = this.fb.group({
    code: this.fb.control('', [Validators.required, Validators.pattern(CODE_PATTERN)]),
    name: this.fb.control('', [Validators.required, Validators.maxLength(NAME_MAX_LENGTH)]),
    price: this.fb.control<number | null>(null, [Validators.required, Validators.min(PRICE_MIN), Validators.max(PRICE_MAX)]),
    durationMinutes: this.fb.control<number | null>(null, [Validators.required, Validators.min(DURATION_MIN), Validators.max(DURATION_MAX)]),
  });

  constructor() {
    effect(() => {
      if (!this.visible()) {
        return;
      }
      const service = this.service();
      untracked(() => {
        this.form.reset({
          code: service?.code ?? '',
          name: service?.name ?? '',
          price: service?.price ?? null,
          durationMinutes: service?.durationMinutes ?? null,
        });
        // The code is the stable identifier: it is only typed when creating
        if (service) {
          this.form.controls.code.disable();
        } else {
          this.form.controls.code.enable();
        }
      });
    });
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { code, name, price, durationMinutes } = this.form.getRawValue();
    this.submitted.emit({ code, name: name.trim(), price: price as number, durationMinutes: durationMinutes as number });
  }
}
