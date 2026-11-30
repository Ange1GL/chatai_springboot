/** Mirrors the backend DayHoursResponse: hours of one weekday (0 = Sunday .. 6 = Saturday) as "HH:MM"; the break is optional. */
export interface DayHoursDto {
  weekday: number;
  opensAt: string;
  closesAt: string;
  breakStartsAt: string | null;
  breakEndsAt: string | null;
}

/** Mirrors the backend TimeBlockResponse: a stretch of time the shop is not taking appointments. Instants are UTC. */
export interface TimeBlockDto {
  id: number;
  startsAt: string;
  endsAt: string;
  reason: string | null;
}
