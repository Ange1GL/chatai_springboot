import { ChangeDetectionStrategy, Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { InputTextModule } from 'primeng/inputtext';
import { SkeletonModule } from 'primeng/skeleton';
import { finalize } from 'rxjs';
import { NumericField, TECHNICAL_FIELDS, TechnicalSettingsDto } from '../../models/system.dto';
import { SystemService } from '../../service/system.service';

const TOAST_LIFE_MS = 3000;

type TechnicalForm = { timeZone: FormControl<string> } & Record<NumericField['key'], FormControl<number>>;

/** Limits the booking rules depend on: only the superadmin can change them. */
@Component({
  selector: 'app-technical-settings-section',
  imports: [ReactiveFormsModule, ButtonModule, InputTextModule, SkeletonModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './technical-settings-section.component.html',
})
export class TechnicalSettingsSectionComponent {
  private readonly system = inject(SystemService);
  private readonly messages = inject(MessageService);
  private readonly fb = inject(NonNullableFormBuilder);

  protected readonly fields = TECHNICAL_FIELDS;
  protected readonly settings = rxResource({ stream: () => this.system.technicalSettings() });
  protected readonly saving = signal(false);

  protected readonly form: FormGroup<TechnicalForm> = this.fb.group({
    timeZone: this.fb.control('', Validators.required),
    slotGridMinutes: this.numeric(TECHNICAL_FIELDS[0]),
    minLeadMinutes: this.numeric(TECHNICAL_FIELDS[1]),
    maxWindowDays: this.numeric(TECHNICAL_FIELDS[2]),
    bufferMinutes: this.numeric(TECHNICAL_FIELDS[3]),
    holdMinutes: this.numeric(TECHNICAL_FIELDS[4]),
    maxActiveAppointments: this.numeric(TECHNICAL_FIELDS[5]),
    cancellationMinHours: this.numeric(TECHNICAL_FIELDS[6]),
  });

  protected readonly loaded = computed(() => this.settings.value() !== undefined);

  constructor() {
    effect(() => {
      const current = this.settings.value();
      if (current) {
        untracked(() => this.form.reset(current));
      }
    });
  }

  protected save(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.saving()) {
      return;
    }
    const request: TechnicalSettingsDto = this.form.getRawValue();
    this.saving.set(true);
    this.system
      .updateTechnicalSettings(request)
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({
        next: () => {
          this.messages.add({ severity: 'success', summary: 'Listo', detail: 'Ajustes técnicos guardados', life: TOAST_LIFE_MS });
          this.settings.reload();
        },
        // errorInterceptor already shows the toast.
        error: () => undefined,
      });
  }

  private numeric(field: NumericField): FormControl<number> {
    return this.fb.control(field.min, [Validators.required, Validators.min(field.min), Validators.max(field.max)]);
  }
}
