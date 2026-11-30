import { ChangeDetectionStrategy, Component, effect, inject, input, model, output, untracked } from '@angular/core';
import { AbstractControl, FormControl, FormGroup, NonNullableFormBuilder, ReactiveFormsModule, ValidationErrors, ValidatorFn, Validators } from '@angular/forms';
import { ButtonModule } from 'primeng/button';
import { DialogModule } from 'primeng/dialog';
import { InputTextModule } from 'primeng/inputtext';
import { fromWallClock } from '@/shared/utils/shop-time.util';
import { BLOCK_REASON_MAX_LENGTH, CreateTimeBlockRequestDto } from '../../models/settings.dto';

interface BlockForm {
  startsAt: FormControl<string>;
  endsAt: FormControl<string>;
  reason: FormControl<string>;
}

/** `datetime-local` texts share one fixed width, so they compare in time order. */
const endAfterStart: ValidatorFn = (group: AbstractControl): ValidationErrors | null => {
  const { startsAt, endsAt } = (group as FormGroup<BlockForm>).getRawValue();
  return startsAt && endsAt && endsAt <= startsAt ? { endBeforeStart: true } : null;
};

/** Blocks a stretch of time (vacation, an errand): the dates are typed in the shop's clock. */
@Component({
  selector: 'app-block-dialog',
  imports: [ReactiveFormsModule, DialogModule, ButtonModule, InputTextModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './block-dialog.component.html',
})
export class BlockDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);

  readonly visible = model(false);
  readonly timeZone = input.required<string>();
  readonly saving = input(false);
  readonly submitted = output<CreateTimeBlockRequestDto>();

  protected readonly reasonMaxLength = BLOCK_REASON_MAX_LENGTH;
  protected readonly form: FormGroup<BlockForm> = this.fb.group(
    {
      startsAt: this.fb.control('', Validators.required),
      endsAt: this.fb.control('', Validators.required),
      reason: this.fb.control('', Validators.maxLength(BLOCK_REASON_MAX_LENGTH)),
    },
    { validators: endAfterStart },
  );

  constructor() {
    effect(() => {
      if (this.visible()) {
        untracked(() => this.form.reset());
      }
    });
  }

  protected submit(): void {
    const { startsAt, endsAt, reason } = this.form.getRawValue();
    const start = fromWallClock(startsAt, this.timeZone());
    const end = fromWallClock(endsAt, this.timeZone());
    if (this.form.invalid || !start || !end) {
      this.form.markAllAsTouched();
      return;
    }
    this.submitted.emit(reason.trim() ? { startsAt: start, endsAt: end, reason: reason.trim() } : { startsAt: start, endsAt: end });
  }
}
