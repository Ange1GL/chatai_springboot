import { CurrencyPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input, model, output } from '@angular/core';
import { ButtonModule } from 'primeng/button';
import { DrawerModule } from 'primeng/drawer';
import { CalendarAppointment, DisplayStatus } from '../../models/calendar.model';
import { STATUS_STYLE } from '../../models/status-style.model';
import { formatLongDay, formatTimeRange } from '../../utils/calendar-format.util';

const MS_PER_MINUTE = 60_000;
const MINUTES_PER_HOUR = 60;

/** The backend only lets the shop close an appointment once it has started. */
const CLOSABLE: readonly DisplayStatus[] = ['in-progress', 'to-close'];
const CANCELLABLE: readonly DisplayStatus[] = ['reserved', 'in-progress', 'to-close'];

@Component({
  selector: 'app-appointment-detail',
  imports: [DrawerModule, ButtonModule, CurrencyPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './appointment-detail.component.html',
})
export class AppointmentDetailComponent {
  readonly appointment = input<CalendarAppointment | null>(null);
  readonly visible = model(false);
  readonly cancelRequested = output<CalendarAppointment>();
  readonly completeRequested = output<CalendarAppointment>();
  readonly noShowRequested = output<CalendarAppointment>();

  protected readonly closable = computed(() => CLOSABLE.includes(this.appointment()?.status ?? 'cancelled'));
  protected readonly cancellable = computed(() => CANCELLABLE.includes(this.appointment()?.status ?? 'cancelled'));

  protected readonly style = computed(() => STATUS_STYLE[this.appointment()?.status ?? 'reserved']);
  protected readonly day = computed(() => {
    const item = this.appointment();
    return item ? formatLongDay(item.start) : '';
  });
  protected readonly range = computed(() => {
    const item = this.appointment();
    return item ? formatTimeRange(item.start, item.end) : '';
  });
  protected readonly duration = computed(() => {
    const item = this.appointment();
    if (!item) {
      return '';
    }
    const minutes = Math.max(0, Math.round((item.end.getTime() - item.start.getTime()) / MS_PER_MINUTE));
    const hours = Math.floor(minutes / MINUTES_PER_HOUR);
    const rest = minutes % MINUTES_PER_HOUR;
    return [hours > 0 ? `${hours} h` : '', rest > 0 || hours === 0 ? `${rest} min` : ''].filter(Boolean).join(' ');
  });
}
