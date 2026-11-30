import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, model, output, untracked } from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  NonNullableFormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { merge } from 'rxjs';
import { ButtonModule } from 'primeng/button';
import { DialogModule } from 'primeng/dialog';
import { InputTextModule } from 'primeng/inputtext';
import { SelectModule } from 'primeng/select';
import { SkeletonModule } from 'primeng/skeleton';
import {
  BookableServiceDto,
  CUSTOMER_NAME_MAX_LENGTH,
  CreateAppointmentRequestDto,
  PHONE_MAX_LENGTH,
  PHONE_PATTERN,
  hasValidPhoneDigits,
} from '../../models/appointment.dto';
import { AppointmentsService } from '../../service/appointments.service';
import { dateKey } from '../../utils/calendar-date.util';

interface NewAppointmentForm {
  phone: FormControl<string>;
  name: FormControl<string>;
  serviceCode: FormControl<string>;
  date: FormControl<string>;
  startsAt: FormControl<string>;
}

/** What the dialog hands over: the request, and the day booked (so the calendar can show it). */
export interface NewAppointmentSubmission {
  request: CreateAppointmentRequestDto;
  day: Date;
}

interface ServiceOption {
  code: string;
  label: string;
}

const phoneDigits: ValidatorFn = (control: AbstractControl<string>): ValidationErrors | null =>
  !control.value || hasValidPhoneDigits(control.value) ? null : { phoneDigits: true };

const toServiceOption = (service: BookableServiceDto): ServiceOption => ({
  code: service.code,
  label: `${service.name} · $${service.price} · ${service.durationMinutes} min`,
});

const parseDateKey = (key: string): Date => {
  const [year, month, day] = key.split('-').map(Number) as [number, number, number];
  return new Date(year, month - 1, day);
};

/** Books for a customer who came in or called: phone and name, a service, a day, and one of the free times the bot would offer. */
@Component({
  selector: 'app-new-appointment-dialog',
  imports: [ReactiveFormsModule, DialogModule, ButtonModule, InputTextModule, SelectModule, SkeletonModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './new-appointment-dialog.component.html',
})
export class NewAppointmentDialogComponent {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly appointmentsService = inject(AppointmentsService);

  readonly visible = model(false);
  /** The day the calendar is showing: the form starts on it. */
  readonly initialDate = input.required<Date>();
  readonly saving = input(false);
  readonly submitted = output<NewAppointmentSubmission>();

  protected readonly nameMaxLength = CUSTOMER_NAME_MAX_LENGTH;
  protected readonly phoneMaxLength = PHONE_MAX_LENGTH;
  protected readonly form: FormGroup<NewAppointmentForm> = this.fb.group({
    phone: this.fb.control('', [Validators.required, Validators.pattern(PHONE_PATTERN), Validators.maxLength(PHONE_MAX_LENGTH), phoneDigits]),
    name: this.fb.control('', [Validators.required, Validators.maxLength(CUSTOMER_NAME_MAX_LENGTH)]),
    serviceCode: this.fb.control('', Validators.required),
    date: this.fb.control('', Validators.required),
    startsAt: this.fb.control('', Validators.required),
  });

  private readonly serviceCode = toSignal(this.form.controls.serviceCode.valueChanges, { initialValue: '' });
  private readonly date = toSignal(this.form.controls.date.valueChanges, { initialValue: '' });
  protected readonly startsAt = toSignal(this.form.controls.startsAt.valueChanges, { initialValue: '' });

  private readonly servicesResource = rxResource({
    params: () => (this.visible() ? true : undefined),
    stream: () => this.appointmentsService.services(),
  });
  private readonly availabilityResource = rxResource({
    params: () => {
      const code = this.serviceCode();
      const date = this.date();
      return this.visible() && code && date ? { code, date } : undefined;
    },
    stream: ({ params }) => this.appointmentsService.availability(params.date, params.code),
  });

  protected readonly serviceOptions = computed(() => (this.servicesResource.value() ?? []).filter((service) => service.active).map(toServiceOption));
  protected readonly servicesLoading = this.servicesResource.isLoading;
  protected readonly slots = computed(() => this.availabilityResource.value()?.slots ?? []);
  protected readonly slotsLoading = this.availabilityResource.isLoading;
  protected readonly slotsFailed = computed(() => this.availabilityResource.error() !== undefined);
  protected readonly askedForSlots = computed(() => this.serviceCode() !== '' && this.date() !== '');

  constructor() {
    // A fresh form every time the dialog opens, on the day the calendar shows
    effect(() => {
      if (this.visible()) {
        const day = dateKey(this.initialDate());
        untracked(() => this.form.reset({ date: day }));
      }
    });
    // The free times belong to one service and one day: choosing another clears the chosen time
    merge(this.form.controls.serviceCode.valueChanges, this.form.controls.date.valueChanges)
      .pipe(takeUntilDestroyed(inject(DestroyRef)))
      .subscribe(() => this.form.controls.startsAt.setValue(''));
  }

  protected pickSlot(startsAt: string): void {
    this.form.controls.startsAt.setValue(startsAt);
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { phone, name, serviceCode, date, startsAt } = this.form.getRawValue();
    this.submitted.emit({
      request: { phone: phone.trim(), name: name.trim(), serviceCode, startsAt },
      day: parseDateKey(date),
    });
  }
}
