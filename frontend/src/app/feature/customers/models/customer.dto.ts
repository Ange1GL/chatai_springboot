/** Mirrors AdminCustomerResponse (the list item; the appointment details are not used here). */
export interface CustomerDto {
  id: number;
  name: string;
  phone: string;
  blocked: boolean;
  appointmentCounts: Record<string, number>;
  createdAt: string;
}

/** Mirrors PageResponse<AdminCustomerResponse>. `nextCursor` is null on the last page. */
export interface CustomersPageDto {
  items: CustomerDto[];
  nextCursor: string | null;
}

/** Mirrors BlockedEntryResponse. The reason is internal: the customer never sees it. */
export interface BlockedEntryDto {
  id: number;
  phone: string;
  name: string | null;
  reason: string;
  customerId: number | null;
  createdAt: string;
}

/** Mirrors BlockedPageResponse. */
export interface BlockedPageDto {
  items: BlockedEntryDto[];
  nextCursor: string | null;
}

/** Mirrors BlockCustomerRequest: the backend blocks by phone and always asks for a reason. */
export interface BlockRequestDto {
  phone: string;
  name?: string;
  reason: string;
}

/** What the list renders, whether it comes from the customers or from the blocked numbers. */
export interface CustomerRow {
  key: string;
  name: string;
  phone: string;
  blocked: boolean;
  /** Id of the blacklist entry; only known when the row comes from the blacklist. */
  blockId: number | null;
  /** Id of the customer; null for a blocked number that never wrote in. */
  customerId: number | null;
  reason: string | null;
}

export const BLACKLIST_REASON_MAX_LENGTH = 500;
export const SEARCH_MAX_LENGTH = 50;
export const PAGE_LIMIT = 20;
