/** Mirrors SystemHealthResponse. */
export interface SystemHealthDto {
  database: boolean;
  jobsByQueueAndStatus: Record<string, Record<string, number>>;
  whatsappConfigured: boolean;
  aiEnabled: boolean;
  aiModel: string;
}

/** Mirrors AiUsageResponse. */
export interface AiUsageEntryDto {
  day: string;
  model: string;
  inputTokens: number;
  outputTokens: number;
  calls: number;
}

export interface AiUsageDto {
  days: number;
  perDay: AiUsageEntryDto[];
  tokensLast24Hours: number;
  dailyTokenBudget: number;
}

/** Mirrors AuditEntryResponse (auth and blacklist audits share it). */
export interface AuditEntryDto {
  id: number;
  event: string;
  userId: number | null;
  actorUserId: number | null;
  subject: string | null;
  ip: string | null;
  details: Record<string, unknown> | null;
  createdAt: string;
}

export interface AuditPageDto {
  items: AuditEntryDto[];
  nextCursor: string | null;
}

export type AuditKind = 'auth' | 'blacklist';

/** The technical limits of ShopSettingsResponse that the superadmin edits. */
export interface TechnicalSettingsDto {
  timeZone: string;
  slotGridMinutes: number;
  minLeadMinutes: number;
  maxWindowDays: number;
  bufferMinutes: number;
  holdMinutes: number;
  maxActiveAppointments: number;
  cancellationMinHours: number;
}

/** Inclusive bounds the backend validates (UpdateTechnicalSettingsRequest). */
export interface NumericField {
  key: Exclude<keyof TechnicalSettingsDto, 'timeZone'>;
  label: string;
  hint: string;
  min: number;
  max: number;
}

export const TECHNICAL_FIELDS: readonly NumericField[] = [
  { key: 'slotGridMinutes', label: 'Intervalo de horarios (min)', hint: 'Cada cuánto se ofrece un horario.', min: 5, max: 60 },
  { key: 'minLeadMinutes', label: 'Anticipación mínima (min)', hint: 'Cuánto antes hay que reservar.', min: 0, max: 1440 },
  { key: 'maxWindowDays', label: 'Ventana de reserva (días)', hint: 'Qué tan adelante se puede reservar.', min: 1, max: 365 },
  { key: 'bufferMinutes', label: 'Margen entre citas (min)', hint: 'Descanso después de cada cita.', min: 0, max: 10 },
  { key: 'holdMinutes', label: 'Apartado de horario (min)', hint: 'Cuánto se aparta un horario mientras se confirma.', min: 1, max: 30 },
  { key: 'maxActiveAppointments', label: 'Citas activas por cliente', hint: 'Máximo de citas pendientes a la vez.', min: 1, max: 10 },
  { key: 'cancellationMinHours', label: 'Cancelación mínima (horas)', hint: 'Antes de eso el cliente ya no cancela solo.', min: 0, max: 72 },
];

export const AUDIT_PAGE_LIMIT = 20;
export const AI_USAGE_DAYS = 14;
