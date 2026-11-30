import { TimeBlockDto } from '@/shared/models/schedule.dto';

/** Mirrors ShopSettingsResponse (the technical limits are read-only here; the superadmin edits them). */
export interface ShopSettingsDto {
  name: string;
  timeZone: string;
  slotGridMinutes: number;
  minLeadMinutes: number;
  maxWindowDays: number;
  bufferMinutes: number;
  holdMinutes: number;
  maxActiveAppointments: number;
  cancellationMinHours: number;
  blockedMessage: string;
}

/** Mirrors UpdateShopProfileRequest. */
export interface UpdateShopProfileRequestDto {
  name?: string;
  blockedMessage?: string;
}

/** Mirrors UpsertHoursRequest: "HH:MM" in the shop's zone; the break is both times or none. */
export interface UpsertHoursRequestDto {
  opensAt: string;
  closesAt: string;
  breakStartsAt: string | null;
  breakEndsAt: string | null;
}

/** Mirrors CreateTimeBlockRequest: instants with a UTC offset. */
export interface CreateTimeBlockRequestDto {
  startsAt: string;
  endsAt: string;
  reason?: string;
}

/** Mirrors CreatedTimeBlockResponse: the block exists even when appointments overlap it. */
export interface CreatedTimeBlockDto extends TimeBlockDto {
  affectedAppointments: unknown[];
}

/** Mirrors TimeBlockPageResponse. */
export interface TimeBlockPageDto {
  items: TimeBlockDto[];
  nextCursor: string | null;
}

export const SHOP_NAME_MAX_LENGTH = 120;
export const BLOCKED_MESSAGE_MAX_LENGTH = 1000;
export const BLOCK_REASON_MAX_LENGTH = 200;
export const BLOCKS_PAGE_LIMIT = 20;
