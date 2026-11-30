import { BlockedEntryDto, CustomerDto, CustomerRow } from './customer.dto';

export type BlacklistFilter = 'all' | 'blacklisted';

export interface CustomerQuery {
  /** Free text sent as `q` (name or phone); it only applies to the customers list. */
  search: string;
  mode: BlacklistFilter;
}

export const INITIAL_QUERY: CustomerQuery = { search: '', mode: 'all' };

const ANONYMOUS_NAME = 'Sin nombre';

export const fromCustomer = (customer: CustomerDto): CustomerRow => ({
  key: `customer-${customer.id}`,
  name: customer.name,
  phone: customer.phone,
  blocked: customer.blocked,
  blockId: null,
  customerId: customer.id,
  reason: null,
});

export const fromBlockedEntry = (entry: BlockedEntryDto): CustomerRow => ({
  key: `blocked-${entry.id}`,
  name: entry.name ?? ANONYMOUS_NAME,
  phone: entry.phone,
  blocked: true,
  blockId: entry.id,
  customerId: entry.customerId,
  reason: entry.reason,
});
