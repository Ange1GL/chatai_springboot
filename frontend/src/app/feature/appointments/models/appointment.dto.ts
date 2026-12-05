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

/** The part of ServiceResponse the booking form needs. */
export interface BookableServiceDto {
  code: string;
  name: string;
  price: number;
  currency: string;
  durationMinutes: number;
  active: boolean;
}

/** One free start of AvailabilityResponse: the instant to send and the shop's clock reading ("HH:mm"). */
export interface SlotDto {
  startsAt: string;
  time: string;
}

/** Mirrors AvailabilityResponse: what the bot would offer for one service on one day. */
export interface AvailabilityDto {
  date: string;
  service: string;
  timeZone: string;
  slots: SlotDto[];
}

/** Mirrors CreateAppointmentRequest: the customer is found by phone or created with this name. */
export interface CreateAppointmentRequestDto {
  phone: string;
  name: string;
  serviceCode: string;
  startsAt: string;
}

/** A customer in the picker of the new appointment form (GET /admin/customers/search). */
export interface CustomerOptionDto {
  id: number;
  name: string | null;
  phone: string;
}

export const CUSTOMER_SEARCH_LIMIT = 10;
export const CUSTOMER_NAME_MAX_LENGTH = 120;
export const PHONE_MAX_LENGTH = 40;
export const PHONE_PATTERN = /^[+\d\s().-]+$/;
const PHONE_MIN_DIGITS = 8;
const PHONE_MAX_DIGITS = 15;

/** The country code is written by the owner, never guessed: the number starts with "+". */
export const hasCountryCode = (phone: string): boolean => phone.trim().startsWith('+');

/** The backend takes 8 to 15 digits once the separators are gone. */
export const hasValidPhoneDigits = (phone: string): boolean => {
  const digits = phone.replace(/\D/g, '').length;
  return digits >= PHONE_MIN_DIGITS && digits <= PHONE_MAX_DIGITS;
};
