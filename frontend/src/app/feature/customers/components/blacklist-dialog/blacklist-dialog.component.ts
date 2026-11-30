import { ChangeDetectionStrategy, Component, computed, effect, input, model, output, untracked } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { map } from 'rxjs';
import { TextareaModule } from 'primeng/textarea';
import { ConfirmDialogComponent } from '@/shared/components/confirm-dialog/confirm-dialog.component';
import { BLACKLIST_REASON_MAX_LENGTH, CustomerRow } from '../../models/customer.dto';

/** Asks for confirmation and the (internal, required) reason before blocking a number. */
@Component({
  selector: 'app-blacklist-dialog',
  imports: [ReactiveFormsModule, TextareaModule, ConfirmDialogComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './blacklist-dialog.component.html',
})
export class BlacklistDialogComponent {
  readonly customer = input<CustomerRow | null>(null);
  readonly visible = model(false);
  readonly busy = input(false);
  /** The trimmed reason. */
  readonly confirmed = output<string>();

  protected readonly maxLength = BLACKLIST_REASON_MAX_LENGTH;
  protected readonly reason = new FormControl('', {
    nonNullable: true,
    validators: [Validators.required, Validators.maxLength(BLACKLIST_REASON_MAX_LENGTH)],
  });
  protected readonly length = toSignal(this.reason.valueChanges.pipe(map((value) => value.length)), { initialValue: 0 });
  protected readonly blank = toSignal(this.reason.valueChanges.pipe(map((value) => value.trim() === '')), { initialValue: true });

  protected readonly message = computed(
    () =>
      `${this.customer()?.name ?? 'El cliente'} no podrá reservar y sus citas futuras se cancelarán. Podrás quitarlo de la lista negra después.`,
  );

  constructor() {
    effect(() => {
      if (!this.visible()) {
        untracked(() => this.reason.reset());
      }
    });
  }

  protected confirm(): void {
    const reason = this.reason.value.trim();
    if (reason) {
      this.confirmed.emit(reason);
    }
  }
}
