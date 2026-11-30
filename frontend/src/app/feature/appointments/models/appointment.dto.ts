import { DayHoursDto, TimeBlockDto } from '@/shared/models/schedule.dto';

/** Backend AppointmentStatus: HELD -> CONFIRMED | EXPIRED; CONFIRMED -> CANCELLED | COMPLETED | NO_SHOW. */
export type AppointmentStatus = 'HELD' | 'CONFIRMED' | 'CANCELLED' | 'COMPLETED' | 'NO_SHOW' | 'EXPIRED';

/** Mirrors the backend AppointmentResponse record. Instants are UTC; the agenda carries the shop time zone. */
export interface AppointmentDto {
  id: number;
  status: AppointmentStatus;
  startsAt: string;
  endsAt: string;
  expiresAt: string | null;
  serviceCode: string;
  serviceName: string;
  price: number;
  currency: string;
  durationMinutes: number;
  customerId: number;
  customerName: string;
  customerPhone: string;
  cancelReason: string | null;
  cancelNote: string | null;
}

/** One day of the agenda, already grouped by the shop's calendar day. */
export interface AgendaDayDto {
  date: string;
  hours: DayHoursDto | null;
  appointments: AppointmentDto[];
  blocks: TimeBlockDto[];
  counts: Record<string, number>;
}

/** Mirrors the backend AgendaResponse record. */
export interface AgendaDto {
  timeZone: string;
  days: AgendaDayDto[];
}

/** The appointments of a range plus the zone their instants must be read in. */
export interface AppointmentsRange {
  timeZone: string;
  appointments: AppointmentDto[];
}

/** One choice of the cancellation list (backend CancellationReasonResponse). */
export interface CancellationReasonDto {
  code: string;
  label: string;
}

/** Mirrors CancelAppointmentRequest: the reason is mandatory, the note is internal and optional. */
export interface CancelAppointmentRequestDto {
  reason: string;
  note?: string;
}

export const CANCEL_NOTE_MAX_LENGTH = 500;
