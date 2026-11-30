import { fromWallClock, toWallClock } from './shop-time.util';

describe('toWallClock', () => {
  it('shows the clock of the shop zone, whatever zone the browser is in', () => {
    // 2026-11-30T01:30:00Z is 19:30 of the 29th in Mexico City (UTC-6, no daylight saving) and 10:30 of the 30th in Tokyo.
    const mexico = toWallClock('2026-11-30T01:30:00Z', 'America/Mexico_City');
    expect([mexico.getFullYear(), mexico.getMonth(), mexico.getDate(), mexico.getHours(), mexico.getMinutes()]).toEqual([2026, 10, 29, 19, 30]);

    const tokyo = toWallClock('2026-11-30T01:30:00Z', 'Asia/Tokyo');
    expect([tokyo.getDate(), tokyo.getHours(), tokyo.getMinutes()]).toEqual([30, 10, 30]);
  });

  it('reads midnight as 00, not 24', () => {
    const midnight = toWallClock('2026-11-30T06:00:00Z', 'America/Mexico_City');
    expect([midnight.getDate(), midnight.getHours()]).toEqual([30, 0]);
  });
});

describe('fromWallClock', () => {
  it('names the instant of a reading in the shop zone', () => {
    expect(fromWallClock('2026-11-29T19:30', 'America/Mexico_City')).toBe('2026-11-30T01:30:00.000Z');
    expect(fromWallClock('2026-11-30T10:30', 'Asia/Tokyo')).toBe('2026-11-30T01:30:00.000Z');
  });

  it('follows daylight saving', () => {
    // July in New York is UTC-4
    expect(fromWallClock('2026-07-04T11:00', 'America/New_York')).toBe('2026-07-04T15:00:00.000Z');
    // December is UTC-5
    expect(fromWallClock('2026-12-04T10:00', 'America/New_York')).toBe('2026-12-04T15:00:00.000Z');
  });

  it('rejects text that is not a date and time', () => {
    expect(fromWallClock('', 'America/Mexico_City')).toBeNull();
    expect(fromWallClock('2026-11-29', 'America/Mexico_City')).toBeNull();
  });
});
