import { AppointmentDto } from './appointment.dto';

export type CalendarView = 'month' | 'week';

/** `in-progress` and `to-close` are not persisted: they come from the clock (an open appointment past its end waits to be closed). */
export type DisplayStatus = 'reserved' | 'in-progress' | 'to-close' | 'finished' | 'no-show' | 'cancelled';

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
