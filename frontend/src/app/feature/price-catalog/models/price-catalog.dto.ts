/** Mirrors ServiceResponse: the admin sees everything, including the internal duration. */
export interface ServiceDto {
  id: number;
  code: string;
  name: string;
  price: number;
  currency: string;
  durationMinutes: number;
  active: boolean;
}

/** Mirrors CreateServiceRequest (the currency defaults to MXN on the backend). */
export interface CreateServiceRequestDto {
  code: string;
  name: string;
  price: number;
  durationMinutes: number;
}

/** Mirrors UpdateServiceRequest: only the fields sent change; the code never does. */
export interface UpdateServiceRequestDto {
  name?: string;
  price?: number;
  durationMinutes?: number;
  active?: boolean;
}

/** What the form emits: the code only matters when creating. */
export type ServiceFormValue = CreateServiceRequestDto;

export const CODE_PATTERN = /^[A-Z][A-Z0-9_]{1,31}$/;
export const NAME_MAX_LENGTH = 80;
export const PRICE_MIN = 0;
export const PRICE_MAX = 100_000;
export const DURATION_MIN = 5;
export const DURATION_MAX = 480;
