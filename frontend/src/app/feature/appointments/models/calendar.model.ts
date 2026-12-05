import { AppointmentDto } from './appointment.dto';

export type CalendarView = 'month' | 'week';

/** `in-progress` and `finished` (for a confirmed appointment past its end) are not persisted: they come from the clock. */
export type DisplayStatus = 'reserved' | 'in-progress' | 'finished' | 'no-show' | 'cancelled';

/** Half-open range [from, to), matching the backend contract. */
export interface DateRange {
  from: Date;
  to: Date;
}

export interface CalendarAppointment {
  id: number;
  start: Date;
  end: Date;
  customerName: string;
  status: DisplayStatus;
  source: AppointmentDto;
}
