import { ChangeDetectionStrategy, Component, computed, DestroyRef, effect, inject, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { finalize, Observable } from 'rxjs';
import { MessageService } from 'primeng/api';
import { ConfirmDialogComponent } from '@/shared/components/confirm-dialog/confirm-dialog.component';
import { ButtonModule } from 'primeng/button';
import { AppointmentDetailComponent } from '../../components/appointment-detail/appointment-detail.component';
import { NewAppointmentDialogComponent, NewAppointmentSubmission } from '../../components/new-appointment-dialog/new-appointment-dialog.component';
import { CancelAppointmentDialogComponent } from '../../components/cancel-appointment-dialog/cancel-appointment-dialog.component';
import { CalendarToolbarComponent } from '../../components/calendar-toolbar/calendar-toolbar.component';
import { DayAgendaComponent } from '../../components/day-agenda/day-agenda.component';
import { MonthGridComponent } from '../../components/month-grid/month-grid.component';
import { WeekStripComponent } from '../../components/week-strip/week-strip.component';
import { CancelAppointmentRequestDto } from '../../models/appointment.dto';
import { CalendarAppointment, CalendarView, DateRange } from '../../models/calendar.model';
import { AppointmentsService } from '../../service/appointments.service';
import { browserTimeZone, toWallClock } from '@/shared/utils/shop-time.util';
import {
  buildMonthGrid,
  buildWeek,
  dateKey,
  groupByDay,
  rangeFor,
  shiftPeriod,
  startOfDay,
  toCalendarAppointment,
} from '../../utils/calendar-date.util';
import { formatLongDay, formatPeriodTitle, formatTime } from '../../utils/calendar-format.util';

/** Statuses are derived from the clock, so they are re-derived every minute (a visit can stay open for hours). */
const CLOCK_REFRESH_MS = 60_000;
const SWIPE_MIN_DISTANCE_PX = 60;
const SWIPE_MAX_VERTICAL_DRIFT_PX = 50;

type CloseAction = 'complete' | 'no-show';

const sameRange = (a: DateRange, b: DateRange): boolean =>
  a.from.getTime() === b.from.getTime() && a.to.getTime() === b.to.getTime();

@Component({
  selector: 'app-calendar-page',
  imports: [
    ButtonModule,
    CalendarToolbarComponent,
    MonthGridComponent,
    WeekStripComponent,
    DayAgendaComponent,
    AppointmentDetailComponent,
    CancelAppointmentDialogComponent,
    NewAppointmentDialogComponent,
    ConfirmDialogComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './calendar-page.component.html',
})
export class CalendarPageComponent {
  private readonly appointmentsService = inject(AppointmentsService);
  private readonly messages = inject(MessageService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly newVisible = signal(false);
  protected readonly cancelVisible = signal(false);
  protected readonly cancelTarget = signal<CalendarAppointment | null>(null);
  protected readonly closeVisible = signal(false);
  protected readonly closeAction = signal<CloseAction | null>(null);
  protected readonly closeTarget = signal<CalendarAppointment | null>(null);
  /** True while any action (cancel, complete, no-show) is waiting for the backend. */
  protected readonly acting = signal(false);
  protected readonly closeMessage = computed(() => {
    const target = this.closeTarget();
    const action = this.closeAction();
    if (!target || !action) {
      return '';
    }
    const when = `${formatLongDay(target.start)} a las ${formatTime(target.start)}`;
    return action === 'complete'
      ? `Se marcará como completada la cita de ${target.customerName} del ${when}.`
      : `Se marcará que ${target.customerName} no asistió a la cita del ${when}.`;
  });
  protected readonly view = signal<CalendarView>('month');
  protected readonly selectedDate = signal(startOfDay(new Date()));
  protected readonly detail = signal<CalendarAppointment | null>(null);
  protected readonly detailVisible = signal(false);

  private readonly now = signal(new Date());
  private readonly timeZone = signal(browserTimeZone());
  private swipeStart: { x: number; y: number } | null = null;

  /** Only changes when the visible period changes, so picking a day inside it never refetches. */
  private readonly range = computed(() => rangeFor(this.view(), this.selectedDate()), { equal: sameRange });

  private readonly resource = rxResource({
    params: () => this.range(),
    stream: ({ params }) => this.appointmentsService.findByDateRange(params.from, params.to),
  });

  constructor() {
    // the agenda tells which zone the shop lives in; until then the browser zone is used
    effect(() => {
      const zone = this.resource.value()?.timeZone;
      if (zone) {
        this.timeZone.set(zone);
      }
    });
    const clock = setInterval(() => this.now.set(new Date()), CLOCK_REFRESH_MS);
    this.destroyRef.onDestroy(() => clearInterval(clock));
  }

  protected readonly loading = this.resource.isLoading;
  protected readonly failed = computed(() => this.resource.error() !== undefined);

  protected readonly title = computed(() => formatPeriodTitle(this.view(), this.selectedDate()));
  protected readonly monthDays = computed(() => buildMonthGrid(this.selectedDate()));
  protected readonly weekDays = computed(() => buildWeek(this.selectedDate()));

  protected readonly groups = computed(() => {
    const now = this.now();
    const timeZone = this.timeZone();
    const wallNow = toWallClock(now, timeZone);
    return groupByDay((this.resource.value()?.appointments ?? []).map((dto) => toCalendarAppointment(dto, timeZone, wallNow)));
  });
  protected readonly dayAppointments = computed(() => this.groups().get(dateKey(this.selectedDate())) ?? []);

  protected selectDay(date: Date): void {
    this.selectedDate.set(startOfDay(date));
  }

  protected goToToday(): void {
    this.selectedDate.set(startOfDay(new Date()));
  }

  protected shift(direction: 1 | -1): void {
    this.selectedDate.update((date) => shiftPeriod(this.view(), date, direction));
  }

  protected changeView(view: CalendarView): void {
    this.view.set(view);
  }

  protected openDetail(appointment: CalendarAppointment): void {
    this.detail.set(appointment);
    this.detailVisible.set(true);
  }

  protected createAppointment({ request, day }: NewAppointmentSubmission): void {
    this.run(this.appointmentsService.create(request), 'Cita agendada', request.name, () => {
      this.newVisible.set(false);
      this.selectedDate.set(startOfDay(day));
    });
  }

  protected askCancel(appointment: CalendarAppointment): void {
    this.cancelTarget.set(appointment);
    this.cancelVisible.set(true);
  }

  protected confirmCancel(request: CancelAppointmentRequestDto): void {
    const target = this.cancelTarget();
    if (!target) {
      return;
    }
    this.run(this.appointmentsService.cancel(target.id, request), 'Cita cancelada', target.customerName, () => this.cancelVisible.set(false));
  }

  protected askClose(appointment: CalendarAppointment, action: CloseAction): void {
    this.closeTarget.set(appointment);
    this.closeAction.set(action);
    this.closeVisible.set(true);
  }

  protected confirmClose(): void {
    const target = this.closeTarget();
    const action = this.closeAction();
    if (!target || !action) {
      return;
    }
    const call = action === 'complete' ? this.appointmentsService.complete(target.id) : this.appointmentsService.noShow(target.id);
    const summary = action === 'complete' ? 'Cita completada' : 'Marcada como no asistió';
    this.run(call, summary, target.customerName, () => this.closeVisible.set(false));
  }

  /** Runs one action on an appointment; on success closes its dialog and the drawer, shows a toast and reloads the agenda. */
  private run(call: Observable<unknown>, summary: string, detail: string, closeDialog: () => void): void {
    this.acting.set(true);
    call
      .pipe(
        finalize(() => this.acting.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          closeDialog();
          this.detailVisible.set(false);
          this.messages.add({ severity: 'success', summary, detail });
          this.resource.reload();
        },
        // errorInterceptor already shows the toast; keep the dialog open so the user can retry.
        error: () => undefined,
      });
  }

  protected retry(): void {
    this.resource.reload();
  }

  protected onTouchStart(event: TouchEvent): void {
    const touch = event.touches[0];
    this.swipeStart = touch ? { x: touch.clientX, y: touch.clientY } : null;
  }

  protected onTouchEnd(event: TouchEvent): void {
    const touch = event.changedTouches[0];
    const start = this.swipeStart;
    this.swipeStart = null;
    if (!touch || !start) {
      return;
    }
    const deltaX = touch.clientX - start.x;
    const deltaY = Math.abs(touch.clientY - start.y);
    if (Math.abs(deltaX) >= SWIPE_MIN_DISTANCE_PX && deltaY <= SWIPE_MAX_VERTICAL_DRIFT_PX) {
      this.shift(deltaX < 0 ? 1 : -1);
    }
  }
}
