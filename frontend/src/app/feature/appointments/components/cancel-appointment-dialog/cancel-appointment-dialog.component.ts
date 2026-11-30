import { ChangeDetectionStrategy, Component, computed, effect, inject, input, model, output, untracked } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { SelectModule } from 'primeng/select';
import { TextareaModule } from 'primeng/textarea';
import { ConfirmDialogComponent } from '@/shared/components/confirm-dialog/confirm-dialog.component';
import { CalendarAppointment } from '../../models/calendar.model';
import { CANCEL_NOTE_MAX_LENGTH, CancelAppointmentRequestDto } from '../../models/appointment.dto';
import { AppointmentsService } from '../../service/appointments.service';
import { formatLongDay, formatTime } from '../../utils/calendar-format.util';

interface CancelForm {
  reason: FormControl<string>;
  note: FormControl<string>;
}

/** The shop always says why it cancels (the customer never sees it): the reason comes from the backend's fixed list, the note is free. */
@Component({
  selector: 'app-cancel-appointment-dialog',
  imports: [ConfirmDialogComponent, ReactiveFormsModule, SelectModule, TextareaModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './cancel-appointment-dialog.component.html',
})
export class CancelAppointmentDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly appointmentsService = inject(AppointmentsService);

  readonly visible = model(false);
  readonly appointment = input<CalendarAppointment | null>(null);
  readonly busy = input(false);
  readonly submitted = output<CancelAppointmentRequestDto>();

  protected readonly noteMaxLength = CANCEL_NOTE_MAX_LENGTH;
  protected readonly reasons = rxResource({
    params: () => (this.visible() ? true : undefined),
    stream: () => this.appointmentsService.cancellationReasons(),
  });

  protected readonly form: FormGroup<CancelForm> = this.fb.group({
    reason: this.fb.control('', Validators.required),
    note: this.fb.control('', Validators.maxLength(CANCEL_NOTE_MAX_LENGTH)),
  });

  protected readonly message = computed(() => {
    const target = this.appointment();
    return target
      ? `Se cancelará la cita de ${target.customerName} del ${formatLongDay(target.start)} a las ${formatTime(target.start)}. El cliente no recibe aviso.`
      : '';
  });

  constructor() {
    // A fresh form every time the dialog opens
    effect(() => {
      if (this.visible()) {
        // untracked: resetting reads form state, which must not re-trigger this effect on every keystroke
        untracked(() => this.form.reset());
      }
    });
  }

  protected confirm(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { reason, note } = this.form.getRawValue();
    this.submitted.emit(note.trim() ? { reason, note: note.trim() } : { reason });
  }
}
