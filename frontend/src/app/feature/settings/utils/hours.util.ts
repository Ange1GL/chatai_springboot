import { DayHoursDto } from '@/shared/models/schedule.dto';

/** Weekdays as the backend numbers them (0 = Sunday), in the order a Mexican week reads: Monday first. */
const WEEK_ORDER: readonly number[] = [1, 2, 3, 4, 5, 6, 0];

const WEEKDAY_NAMES: Record<number, string> = {
  0: 'Domingo',
  1: 'Lunes',
  2: 'Martes',
  3: 'Miércoles',
  4: 'Jueves',
  5: 'Viernes',
  6: 'Sábado',
};

export interface DayRow {
  weekday: number;
  name: string;
  /** null when the shop is closed that day. */
  hours: DayHoursDto | null;
}

/** One row per weekday; a day without a stored schedule is closed. */
export const buildWeekRows = (hours: readonly DayHoursDto[]): DayRow[] =>
  WEEK_ORDER.map((weekday) => ({
    weekday,
    name: WEEKDAY_NAMES[weekday] ?? '',
    hours: hours.find((day) => day.weekday === weekday) ?? null,
  }));

/** "HH:MM" compares in time order because it has a fixed width. */
export const isLater = (later: string, earlier: string): boolean => later > earlier;
