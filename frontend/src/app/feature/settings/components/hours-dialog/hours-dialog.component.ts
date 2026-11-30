import { ChangeDetectionStrategy, Component, computed, effect, inject, input, model, output, untracked } from '@angular/core';
import { AbstractControl, FormControl, FormGroup, NonNullableFormBuilder, ReactiveFormsModule, ValidationErrors, ValidatorFn, Validators } from '@angular/forms';
import { ButtonModule } from 'primeng/button';
import { DialogModule } from 'primeng/dialog';
import { InputTextModule } from 'primeng/inputtext';
import { UpsertHoursRequestDto } from '../../models/settings.dto';
import { DayRow, isLater } from '../../utils/hours.util';

interface HoursForm {
  opensAt: FormControl<string>;
  closesAt: FormControl<string>;
  breakStartsAt: FormControl<string>;
  breakEndsAt: FormControl<string>;
}

/** The same rules the backend applies, so the owner sees the mistake before sending: closing after opening, a whole break inside the day. */
const hoursRules: ValidatorFn = (group: AbstractControl): ValidationErrors | null => {
  const { opensAt, closesAt, breakStartsAt, breakEndsAt } = (group as FormGroup<HoursForm>).getRawValue();
  if (opensAt && closesAt && !isLater(closesAt, opensAt)) {
    return { closeBeforeOpen: true };
  }
  if (Boolean(breakStartsAt) !== Boolean(breakEndsAt)) {
    return { incompleteBreak: true };
  }
  if (breakStartsAt && breakEndsAt && (!isLater(breakEndsAt, breakStartsAt) || breakStartsAt < opensAt || breakEndsAt > closesAt)) {
    return { breakOutside: true };
  }
  return null;
};

@Component({
  selector: 'app-hours-dialog',
  imports: [ReactiveFormsModule, DialogModule, ButtonModule, InputTextModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './hours-dialog.component.html',
})
export class HoursDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly visible = model(false);
  readonly day = input<DayRow | null>(null);
  readonly saving = input(false);
  readonly submitted = output<UpsertHoursRequestDto>();

  protected readonly header = computed(() => `Horario del ${this.day()?.name.toLowerCase() ?? 'día'}`);
  protected readonly form: FormGroup<HoursForm> = this.fb.group(
    {
      opensAt: this.fb.control('', Validators.required),
      closesAt: this.fb.control('', Validators.required),
      breakStartsAt: this.fb.control(''),
      breakEndsAt: this.fb.control(''),
    },
    { validators: hoursRules },
  );

  constructor() {
    effect(() => {
      if (!this.visible()) {
        return;
      }
      const hours = this.day()?.hours;
      untracked(() =>
        this.form.reset({
          opensAt: hours?.opensAt ?? '09:00',
          closesAt: hours?.closesAt ?? '18:00',
          breakStartsAt: hours?.breakStartsAt ?? '',
          breakEndsAt: hours?.breakEndsAt ?? '',
        }),
      );
    });
  }

  protected clearBreak(): void {
    this.form.patchValue({ breakStartsAt: '', breakEndsAt: '' });
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { opensAt, closesAt, breakStartsAt, breakEndsAt } = this.form.getRawValue();
    this.submitted.emit({ opensAt, closesAt, breakStartsAt: breakStartsAt || null, breakEndsAt: breakEndsAt || null });
  }
}
