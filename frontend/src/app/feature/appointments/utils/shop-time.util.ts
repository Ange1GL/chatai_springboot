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
