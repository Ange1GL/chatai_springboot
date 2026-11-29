-- RN-35, RN-36: the customer can look at, cancel and move their own appointments, which adds three conversation steps.
-- (The step is stored as text; the check only lists the values the state machine may write.)
alter table conversation drop constraint ck_conversation_step;

alter table conversation add constraint ck_conversation_step check (step in (
    'IDLE', 'AWAITING_NAME', 'SELECTING_SERVICE', 'SELECTING_DAY', 'SELECTING_SLOT', 'CONFIRMING',
    'MY_APPOINTMENTS', 'APPOINTMENT_ACTION', 'CANCEL_CONFIRMING'));

-- The customer's upcoming appointments are read by customer and start time.
create index ix_appointment_customer_starts on appointment (customer_id, starts_at);
