const WALL_CLOCK_FORMAT_OPTIONS: Intl.DateTimeFormatOptions = {
  hourCycle: 'h23',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
};

/** The zone of the browser, used until the agenda says which one the shop lives in. */
export const browserTimeZone = (): string => Intl.DateTimeFormat().resolvedOptions().timeZone;

/**
 * The clock reading of an instant in `timeZone`, as a Date whose LOCAL fields show that reading. The calendar works with local
 * fields (day keys, hours), so this makes it show the shop's wall clock even when the browser is in another zone.
 */
export const toWallClock = (instant: string | Date, timeZone: string): Date => {
  const date = typeof instant === 'string' ? new Date(instant) : instant;
  const parts = new Intl.DateTimeFormat('en-CA', { ...WALL_CLOCK_FORMAT_OPTIONS, timeZone }).formatToParts(date);
  const read = (type: Intl.DateTimeFormatPartTypes): number => Number(parts.find((part) => part.type === type)?.value);
  return new Date(read('year'), read('month') - 1, read('day'), read('hour'), read('minute'), read('second'));
};

/** The UTC milliseconds that read the same as the wall clock of `instantMs` in `timeZone`. */
const wallClockAsUtcMs = (instantMs: number, timeZone: string): number => {
  const wall = toWallClock(new Date(instantMs), timeZone);
  return Date.UTC(wall.getFullYear(), wall.getMonth(), wall.getDate(), wall.getHours(), wall.getMinutes(), wall.getSeconds());
};

const LOCAL_DATE_TIME = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})$/;

/**
 * Turns a clock reading typed in the shop's zone (`YYYY-MM-DDTHH:mm`, what a datetime-local input gives) into the UTC instant
 * it names. The offset is looked up twice so a reading right after a daylight-saving change still lands on the right instant.
 * Returns null when the text is not a date and time.
 */
export const fromWallClock = (local: string, timeZone: string): string | null => {
  const match = LOCAL_DATE_TIME.exec(local);
  if (!match) {
    return null;
  }
  const [year, month, day, hour, minute] = match.slice(1).map(Number) as [number, number, number, number, number];
  const asUtc = Date.UTC(year, month - 1, day, hour, minute);
  const firstGuess = asUtc - (wallClockAsUtcMs(asUtc, timeZone) - asUtc);
  const secondGuess = asUtc - (wallClockAsUtcMs(firstGuess, timeZone) - firstGuess);
  return new Date(secondGuess).toISOString();
};
