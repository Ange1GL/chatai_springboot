-- RN-03: prices are whole currency units (200 means 200 pesos), not cents.
-- Existing rows keep their meaning: 15000 cents becomes 150. The >= 0 check constraints follow the renamed columns.

alter table service rename column price_cents to price;
update service set price = round(price / 100.0);

alter table appointment rename column price_cents_snapshot to price_snapshot;
update appointment set price_snapshot = round(price_snapshot / 100.0);
