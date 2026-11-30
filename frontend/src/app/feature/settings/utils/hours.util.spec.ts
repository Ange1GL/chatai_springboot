import { buildWeekRows, isLater } from './hours.util';

describe('hours.util', () => {
  it('lists Monday first and Sunday last, closed when there is no schedule', () => {
    const rows = buildWeekRows([{ weekday: 0, opensAt: '10:00', closesAt: '14:00', breakStartsAt: null, breakEndsAt: null }]);

    expect(rows.map((row) => row.name)).toEqual(['Lunes', 'Martes', 'Miércoles', 'Jueves', 'Viernes', 'Sábado', 'Domingo']);
    expect(rows[0]?.hours).toBeNull();
    expect(rows[6]?.hours?.opensAt).toBe('10:00');
  });

  it('orders HH:MM texts as times', () => {
    expect(isLater('18:00', '09:00')).toBe(true);
    expect(isLater('09:00', '18:00')).toBe(false);
    expect(isLater('09:00', '09:00')).toBe(false);
  });
});
