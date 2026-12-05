import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, model, output, signal, untracked } from '@angular/core';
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
import { Subject, debounceTime, distinctUntilChanged, merge } from 'rxjs';
import { ButtonModule } from 'primeng/button';
import { DialogModule } from 'primeng/dialog';
import { InputTextModule } from 'primeng/inputtext';
import { SelectButtonModule } from 'primeng/selectbutton';
import { SelectModule } from 'primeng/select';
import { SkeletonModule } from 'primeng/skeleton';
import {
  BookableServiceDto,
  CUSTOMER_NAME_MAX_LENGTH,
  CreateAppointmentRequestDto,
  CustomerOptionDto,
  PHONE_MAX_LENGTH,
  PHONE_PATTERN,
  hasCountryCode,
  hasValidPhoneDigits,
} from '../../models/appointment.dto';
import { AppointmentsService } from '../../service/appointments.service';
import { dateKey } from '../../utils/calendar-date.util';

type CustomerMode = 'existing' | 'new';

interface NewAppointmentForm {
  mode: FormControl<CustomerMode>;
  customer: FormControl<CustomerOptionDto | null>;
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

interface CustomerChoice {
  label: string;
  customer: CustomerOptionDto;
}

const MODE_OPTIONS: { label: string; value: CustomerMode }[] = [
  { label: 'Cliente existente', value: 'existing' },
  { label: 'Cliente nuevo', value: 'new' },
];
const CUSTOMER_SEARCH_DEBOUNCE_MS = 300;

const toCustomerChoice = (customer: CustomerOptionDto): CustomerChoice => ({
  customer,
  label: customer.name?.trim() ? `${customer.name.trim()} · ${customer.phone}` : customer.phone,
});

interface ServiceOption {
  code: string;
  label: string;
}

const phoneCountryCode: ValidatorFn = (control: AbstractControl<string>): ValidationErrors | null =>
  !control.value || hasCountryCode(control.value) ? null : { phoneCountryCode: true };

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

/** Books for a customer who came in or called: one picked from the existing ones, or a new one (phone and name), a service, a day, and one of the free times the bot would offer. */
@Component({
  selector: 'app-new-appointment-dialog',
  imports: [ReactiveFormsModule, DialogModule, ButtonModule, InputTextModule, SelectModule, SelectButtonModule, SkeletonModule],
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
  protected readonly modeOptions = MODE_OPTIONS;
  protected readonly form: FormGroup<NewAppointmentForm> = this.fb.group({
    mode: this.fb.control<CustomerMode>('existing'),
    customer: this.fb.control<CustomerOptionDto | null>(null, Validators.required),
    phone: this.fb.control('', [Validators.required, Validators.pattern(PHONE_PATTERN), Validators.maxLength(PHONE_MAX_LENGTH), phoneCountryCode, phoneDigits]),
    name: this.fb.control('', [Validators.required, Validators.maxLength(CUSTOMER_NAME_MAX_LENGTH)]),
    serviceCode: this.fb.control('', Validators.required),
    date: this.fb.control('', Validators.required),
    startsAt: this.fb.control('', Validators.required),
  });

  private readonly customerQuery = signal('');
  private readonly typedQuery = new Subject<string>();
  private readonly mode = toSignal(this.form.controls.mode.valueChanges, { initialValue: 'existing' as CustomerMode });
  private readonly pickedCustomer = toSignal(this.form.controls.customer.valueChanges, { initialValue: null });
  private readonly serviceCode = toSignal(this.form.controls.serviceCode.valueChanges, { initialValue: '' });
  private readonly date = toSignal(this.form.controls.date.valueChanges, { initialValue: '' });
  protected readonly startsAt = toSignal(this.form.controls.startsAt.valueChanges, { initialValue: '' });

  private readonly servicesResource = rxResource({
    params: () => (this.visible() ? true : undefined),
    stream: () => this.appointmentsService.services(),
  });
  private readonly customersResource = rxResource({
    params: () => (this.visible() && this.mode() === 'existing' ? { query: this.customerQuery() } : undefined),
    stream: ({ params }) => this.appointmentsService.searchCustomers(params.query),
  });
  private readonly availabilityResource = rxResource({
    params: () => {
      const code = this.serviceCode();
      const date = this.date();
      return this.visible() && code && date ? { code, date } : undefined;
    },
    stream: ({ params }) => this.appointmentsService.availability(params.date, params.code),
  });

  /** The found customers, plus the picked one (a new search may no longer contain them and the select would go blank). */
  protected readonly customerChoices = computed(() => {
    const found = (this.customersResource.value() ?? []).map(toCustomerChoice);
    const picked = this.pickedCustomer();
    return picked && !found.some((choice) => choice.customer.id === picked.id) ? [toCustomerChoice(picked), ...found] : found;
  });
  protected readonly customersLoading = this.customersResource.isLoading;
  protected readonly isNewCustomer = computed(() => this.mode() === 'new');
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
        untracked(() => {
          this.customerQuery.set('');
          this.form.reset({ date: day });
        });
      }
    });
    // Only the fields of the chosen way of naming the customer count: a disabled control is skipped by the validation
    this.form.controls.mode.valueChanges.pipe(takeUntilDestroyed(inject(DestroyRef))).subscribe((mode) => this.applyMode(mode));
    this.applyMode('existing');
    this.typedQuery
      .pipe(debounceTime(CUSTOMER_SEARCH_DEBOUNCE_MS), distinctUntilChanged(), takeUntilDestroyed(inject(DestroyRef)))
      .subscribe((query) => this.customerQuery.set(query));
    // The free times belong to one service and one day: choosing another clears the chosen time
    merge(this.form.controls.serviceCode.valueChanges, this.form.controls.date.valueChanges)
      .pipe(takeUntilDestroyed(inject(DestroyRef)))
      .subscribe(() => this.form.controls.startsAt.setValue(''));
  }

  protected searchCustomers(query: string): void {
    this.typedQuery.next(query);
  }

  private applyMode(mode: CustomerMode): void {
    const { customer, phone, name } = this.form.controls;
    const existing = mode === 'existing';
    const setEnabled = (control: AbstractControl, enabled: boolean): void =>
      enabled ? control.enable({ emitEvent: false }) : control.disable({ emitEvent: false });
    setEnabled(customer, existing);
    setEnabled(phone, !existing);
    setEnabled(name, !existing);
  }

  protected pickSlot(startsAt: string): void {
    this.form.controls.startsAt.setValue(startsAt);
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { mode, customer, phone, name, serviceCode, date, startsAt } = this.form.getRawValue();
    const who =
      mode === 'existing' && customer
        ? { phone: customer.phone, name: customer.name?.trim() || customer.phone }
        : { phone: phone.trim(), name: name.trim() };
    this.submitted.emit({
      request: { ...who, serviceCode, startsAt },
      day: parseDateKey(date),
    });
  }
}
