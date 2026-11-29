-- RN-56: why the shop cancelled an appointment or marked it as a no-show. Internal: the customer never sees it.
-- Empty on older appointments and on the ones the customer cancels or moves.

alter table appointment
    add column cancel_reason varchar(20),
    add column cancel_note   text;

alter table appointment
    add constraint ck_appointment_cancel_reason check (
        cancel_reason is null or cancel_reason in ('CUSTOMER_LATE', 'CUSTOMER_NO_SHOW', 'PERSONAL', 'OTHER')),
    add constraint ck_appointment_cancel_note_len check (cancel_note is null or char_length(cancel_note) <= 500);
