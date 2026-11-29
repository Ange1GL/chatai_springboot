-- RN-23: the database is the only source of truth for preventing double bookings.
-- Single barber, so there is no barber column: any two HELD/CONFIRMED ranges must not overlap.
-- Ranges are half-open '[)', so back-to-back appointments (10:00-10:30 and 10:30-11:00) are fine.
-- A violation raises SQLSTATE 23P01, which the service turns into SlotTakenException.
-- JPA cannot model this constraint, so it lives in SQL.
create extension if not exists btree_gist;

alter table appointment
    add constraint ex_appointment_no_overlap
    exclude using gist (tstzrange(starts_at, ends_at, '[)') with &&)
    where (status in ('HELD', 'CONFIRMED'));
