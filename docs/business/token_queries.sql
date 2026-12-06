-- Queries to read the cost test AND a real shop later ("from date X to date Y: how many customers, bookings, tokens, cost").
-- Run with psql against the database:
--   docker exec -i barbershop-postgres psql -U admin -d barbershop_java_costtest -f - < docs/business/token_queries.sql
-- Set the window and the prices below (DeepSeek, US$ per million tokens). Dates are shop-local days, [from, to).
\set from '''2026-12-01'''
\set to '''2027-01-01'''
\set price_in 0.30
\set price_out 1.20
\set mxn_per_usd 18

-- Helper window as timestamptz in the shop time zone.
create temp view win as
select (:from::date)::timestamp at time zone 'America/Mexico_City' as t0,
       (:to::date)::timestamp   at time zone 'America/Mexico_City' as t1;

-- 1. Volume in the window: customers, conversations, messages, how many needed the AI.
select (select count(*) from customer, win where created_at >= t0 and created_at < t1)                     as new_customers,
       (select count(distinct m.conversation_id) from conversation_message m, win where m.created_at >= t0 and m.created_at < t1) as active_conversations,
       (select count(*) from conversation_message m, win where m.direction = 'IN'  and m.created_at >= t0 and m.created_at < t1) as messages_in,
       (select count(*) from conversation_message m, win where m.direction = 'OUT' and m.created_at >= t0 and m.created_at < t1) as messages_out_billable_by_meta,
       (select count(distinct u.conversation_id) from ai_usage u, win where u.created_at >= t0 and u.created_at < t1) as conversations_with_ai,
       (select count(*) from ai_usage u, win where u.created_at >= t0 and u.created_at < t1)                  as ai_turns;

-- 2. Tokens and cost in the window.
select coalesce(sum(input_tokens), 0) as tokens_in, coalesce(sum(output_tokens), 0) as tokens_out,
       round(coalesce(sum(input_tokens) * :price_in + sum(output_tokens) * :price_out, 0) / 1000000.0, 4)                as cost_usd,
       round(coalesce(sum(input_tokens) * :price_in + sum(output_tokens) * :price_out, 0) / 1000000.0 * :mxn_per_usd, 2) as cost_mxn
from ai_usage u, win where u.created_at >= t0 and u.created_at < t1;

-- 3. Per AI turn: average and spread (the fixed prompt + tools is the floor of input_tokens).
select count(*) as turns, round(avg(input_tokens)) as avg_in, round(avg(output_tokens)) as avg_out,
       min(input_tokens) as min_in, percentile_disc(0.5) within group (order by input_tokens) as p50_in,
       percentile_disc(0.95) within group (order by input_tokens) as p95_in, max(input_tokens) as max_in
from ai_usage u, win where u.created_at >= t0 and u.created_at < t1;

-- 4. Per day in the shop time zone: conversations, AI turns, tokens (compare the tokens with app.ai.daily-token-budget, 200000).
select (u.created_at at time zone 'America/Mexico_City')::date as day, count(*) as ai_turns, sum(input_tokens + output_tokens) as tokens
from ai_usage u, win where u.created_at >= t0 and u.created_at < t1 group by 1 order by 1;

-- 5. Bookings made in the window by status (what the shop gets from the bot).
select a.status, count(*) as appointments, round(avg(a.price_snapshot)) as avg_price_mxn, sum(a.price_snapshot) as revenue_mxn
from appointment a, win where a.created_at >= t0 and a.created_at < t1 group by 1 order by 2 desc;

-- 6. Cost per confirmed appointment and the share of conversations that never touched the AI.
with c as (select coalesce(sum(input_tokens) * :price_in + sum(output_tokens) * :price_out, 0) / 1000000.0 as usd
           from ai_usage u, win where u.created_at >= t0 and u.created_at < t1),
     a as (select count(*) as n from appointment a, win where a.status in ('CONFIRMED', 'COMPLETED', 'NO_SHOW') and a.confirmed_at >= t0 and a.confirmed_at < t1),
     k as (select count(*) as total,
                  count(*) filter (where not exists (select 1 from ai_usage u where u.conversation_id = cv.conversation_id)) as without_ai
           from conversation cv, win where cv.created_at >= t0 and cv.created_at < t1)
select round(c.usd, 4) as ai_cost_usd, a.n as confirmed_bookings, round(c.usd / nullif(a.n, 0), 5) as usd_per_booking,
       round(100.0 * k.without_ai / nullif(k.total, 0), 1) as pct_conversations_without_ai
from c, a, k;

-- 7. Messages the bot sent per conversation (Meta bills each delivered one after the 1,000 free a month per number).
select round(avg(n), 1) as avg_out_per_conversation, max(n) as max_out, sum(n) as total_out
from (select m.conversation_id, count(*) as n from conversation_message m, win
      where m.direction = 'OUT' and m.created_at >= t0 and m.created_at < t1 group by 1) t;

-- 8. Meta estimate for the window: outbound messages minus 1,000 free, at an assumed rate (US$ per message, UNVERIFIED for Mexico).
select greatest(count(*) - 1000, 0) as paid_messages, round(greatest(count(*) - 1000, 0) * 0.0085, 2) as usd_at_0_0085
from conversation_message m, win where m.direction = 'OUT' and m.created_at >= t0 and m.created_at < t1;

-- 9. CAPACITY: can one barber handle the demand? Booked minutes per day against the open minutes (breaks excluded). Days near 100% are full.
with d as (
  select (a.starts_at at time zone 'America/Mexico_City')::date as day, count(*) as appointments,
         sum(extract(epoch from (a.ends_at - a.starts_at)) / 60)::int as booked_min
  from appointment a where a.status in ('HELD', 'CONFIRMED') group by 1)
select d.day, d.appointments, d.booked_min, o.open_min, round(100.0 * d.booked_min / nullif(o.open_min, 0)) as pct_full
from d
left join lateral (select (extract(epoch from (h.closes_at - h.opens_at)) / 60 - coalesce(extract(epoch from (h.break_ends_at - h.break_starts_at)) / 60, 0))::int as open_min
                   from business_hours h where h.weekday = extract(dow from d.day)::int) o on true
order by d.day;

-- 10. Stuck or failing background work during the run.
select queue, status, count(*), max(last_error) from job group by queue, status;
