import { AppointmentDto, AppointmentStatus } from '../models/appointment.dto';
import {
  addMonths,
  buildMonthGrid,
  dateKey,
  displayStatus,
  groupByDay,
  rangeFor,
  splitRange,
  startOfWeek,
  toCalendarAppointment,
} from './calendar-date.util';

const dto = (id: number, startsAt: string, endsAt: string, status: AppointmentStatus = 'CONFIRMED'): AppointmentDto => ({
  id,
  status,
  startsAt,
  endsAt,
  expiresAt: null,
  serviceCode: 'HAIRCUT',
  serviceName: 'Corte básico',
  price: 60,
  currency: 'MXN',
  durationMinutes: 60,
  customerId: 1,
  customerName: 'Ana',
  customerPhone: '5215512345678',
  cancelReason: null,
  cancelNote: null,
});

/** The shop zone has no daylight saving (UTC-6), so a local 10:00 is 16:00Z. */
const TZ = 'America/Mexico_City';
const at = (hour: number): string => `2026-10-04T${String(hour + 6).padStart(2, '0')}:00:00Z`;

describe('calendar-date.util', () => {
  it('starts weeks on Monday, including Sundays', () => {
    expect(dateKey(startOfWeek(new Date(2026, 9, 4)))).toBe('2026-09-28'); // Sunday
    expect(dateKey(startOfWeek(new Date(2026, 9, 5)))).toBe('2026-10-05'); // Monday
  });

  it('builds a month grid of full weeks', () => {
    const grid = buildMonthGrid(new Date(2026, 9, 15)); // October 2026
    expect(grid.length % 7).toBe(0);
    expect(dateKey(grid[0] as Date)).toBe('2026-09-28');
    expect(dateKey(grid[grid.length - 1] as Date)).toBe('2026-11-01');
  });

  it('handles a 4-week month that starts on Monday (Feb 2027)', () => {
    expect(buildMonthGrid(new Date(2027, 1, 10)).length).toBe(28);
  });

  it('uses a half-open range ending at the midnight after the last visible day', () => {
    const { from, to } = rangeFor('week', new Date(2026, 9, 7));
    expect(dateKey(from)).toBe('2026-10-05');
    expect(dateKey(to)).toBe('2026-10-12');
  });

  it('clamps the day when moving months and crosses years', () => {
    expect(dateKey(addMonths(new Date(2028, 0, 31), 1))).toBe('2028-02-29');
    expect(dateKey(addMonths(new Date(2026, 11, 15), 1))).toBe('2027-01-15');
  });

  it('derives the display status from the clock', () => {
    const now = new Date(2026, 9, 4, 10, 30);
    const status = (id: number, from: number, to: number, persisted: AppointmentStatus = 'CONFIRMED') =>
      toCalendarAppointment(dto(id, at(from), at(to), persisted), TZ, now).status;
    expect(status(1, 11, 12)).toBe('reserved');
    expect(status(2, 10, 11)).toBe('in-progress');
    expect(status(3, 8, 9)).toBe('finished');
    expect(status(4, 8, 9, 'COMPLETED')).toBe('finished');
    expect(status(5, 8, 9, 'NO_SHOW')).toBe('no-show');
    expect(status(6, 11, 12, 'CANCELLED')).toBe('cancelled');
    expect(status(7, 11, 12, 'EXPIRED')).toBe('cancelled');
  });

  it('only lets the clock change the open statuses', () => {
    const start = new Date(2026, 9, 4, 8);
    const end = new Date(2026, 9, 4, 9);
    const later = new Date(2026, 9, 4, 18);
    expect(displayStatus('COMPLETED', start, end, later)).toBe('finished');
    expect(displayStatus('HELD', start, end, later)).toBe('cancelled');
  });

  it('splits a long range into pieces of at most 31 days', () => {
    const pieces = splitRange(new Date(2026, 9, 1), new Date(2026, 10, 12));
    expect(pieces.map((p) => [dateKey(p.from), dateKey(p.to)])).toEqual([
      ['2026-10-01', '2026-11-01'],
      ['2026-11-01', '2026-11-12'],
    ]);
    expect(splitRange(new Date(2026, 9, 1), new Date(2026, 9, 8)).length).toBe(1);
  });

  it('groups by start day sorted by time', () => {
    const now = new Date(2026, 9, 4);
    const groups = groupByDay([
      toCalendarAppointment(dto(1, '2026-10-04T21:00:00Z', '2026-10-04T22:00:00Z'), TZ, now),
      toCalendarAppointment(dto(2, '2026-10-04T15:00:00Z', '2026-10-04T16:00:00Z'), TZ, now),
      toCalendarAppointment(dto(3, '2026-10-05T15:00:00Z', '2026-10-05T16:00:00Z'), TZ, now),
    ]);
    expect(groups.get('2026-10-04')?.map((a) => a.id)).toEqual([2, 1]);
    expect(groups.get('2026-10-05')?.length).toBe(1);
  });
});
