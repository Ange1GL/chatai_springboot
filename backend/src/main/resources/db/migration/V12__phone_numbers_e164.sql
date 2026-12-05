-- Phone numbers are stored in one form: "+" and the digits, the Mexican mobile marker dropped ("5217712710797" -> "+527712710797").
-- The same rule as PhoneNumbers.canonical. Anonymized customers ("deleted-<id>") and rows already with "+" are left alone.

create or replace function pg_temp.to_e164(raw text) returns text as $$
    select case
        when raw ~ '^521[0-9]{10}$' then '+52' || substr(raw, 4)
        when raw ~ '^[0-9]{8,15}$'  then '+' || raw
        else raw
    end
$$ language sql immutable;

-- Two rows that would become the same number cannot be merged here (appointments and chats point at them): stop and say which.
do $$
begin
    if exists (select 1 from customer group by pg_temp.to_e164(wa_number) having count(*) > 1) then
        raise exception 'Two customers would share one phone number after normalizing; merge them by hand before migrating';
    end if;
    if exists (select 1 from blocked_customer where removed_at is null group by pg_temp.to_e164(wa_number) having count(*) > 1) then
        raise exception 'Two active blocks would share one phone number after normalizing; remove one by hand before migrating';
    end if;
end $$;

update customer set wa_number = pg_temp.to_e164(wa_number) where wa_number <> pg_temp.to_e164(wa_number);
update blocked_customer set wa_number = pg_temp.to_e164(wa_number) where wa_number <> pg_temp.to_e164(wa_number);
