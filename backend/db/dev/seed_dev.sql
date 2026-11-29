-- =====================================================================================================================
-- SOLO DESARROLLO (no es migración de Flyway, no va en el jar). Se puede correr las veces que quieras.
-- Deja: configuración inicial, catálogo, horario y datos de prueba para revisar empalmes (overlap), días llenos, etc.
-- Los usuarios admin NO van aquí (su contraseña es un hash): los crea DevUsersSeeder con el .env.
--
-- Uso (desde backend_java):
--   Get-Content db\dev\seed_dev.sql -Raw | docker exec -i barbershop-postgres psql -U admin -d barbershop_java -v ON_ERROR_STOP=1 -1
-- Con tu número de WhatsApp (para probar cancelar, mover, límite de 2 citas, bloqueo):
--   ... psql -U admin -d barbershop_java -v ON_ERROR_STOP=1 -1 -v mi_numero=5215512345678 -v mi_escenario=una_cita
-- mi_escenario: limpio (default) | una_cita | dos_citas | cita_proxima | bloqueado   (explicados en docs/test.md)
-- =====================================================================================================================

\if :{?mi_numero}
\else
  \set mi_numero ''
\endif
\if :{?mi_escenario}
\else
  \set mi_escenario 'limpio'
\endif

-- Fechas en hora de la barbería. dia1 = siguiente día que abre (domingo cerrado); dia2 = el siguiente a ese.
select case when :'mi_numero' ~ '^521[0-9]{10}$' then '52' || substr(:'mi_numero', 4) else :'mi_numero' end as canonico,
       (:'mi_numero' <> '') as hay_numero,
       (:'mi_escenario' = 'una_cita')     as e_una,
       (:'mi_escenario' = 'dos_citas')    as e_dos,
       (:'mi_escenario' = 'cita_proxima') as e_proxima,
       (:'mi_escenario' = 'bloqueado')    as e_bloqueado,
       (:'mi_escenario' in ('limpio', 'una_cita', 'dos_citas', 'cita_proxima', 'bloqueado')) as e_valido,
       (d1.d) as dia1,
       (case when extract(dow from d1.d + 1) = 0 then d1.d + 2 else d1.d + 1 end) as dia2,
       ((now() at time zone 'America/Mexico_City')::date - 1) as ayer
from (select case when extract(dow from (now() at time zone 'America/Mexico_City')::date + 1) = 0
                  then (now() at time zone 'America/Mexico_City')::date + 2
                  else (now() at time zone 'America/Mexico_City')::date + 1 end as d) d1
\gset

\if :e_valido
\else
  \echo 'ERROR: mi_escenario debe ser limpio, una_cita, dos_citas, cita_proxima o bloqueado'
  \quit
\endif

-- 1) CONFIGURACIÓN INICIAL (una fila)
insert into shop_settings (shop_settings_id, name, time_zone, slot_grid_minutes, min_lead_minutes, max_window_days,
                           buffer_minutes, hold_minutes, max_active_appointments, cancellation_min_hours)
values (1, 'Barbería de Prueba', 'America/Mexico_City', 15, 60, 30, 0, 5, 2, 2)
on conflict (shop_settings_id) do update set
    name = excluded.name, time_zone = excluded.time_zone,
    slot_grid_minutes = excluded.slot_grid_minutes,             -- horarios cada 15 min
    min_lead_minutes = excluded.min_lead_minutes,               -- reservar con 60 min de anticipación
    max_window_days = excluded.max_window_days,                 -- hasta 30 días adelante
    buffer_minutes = excluded.buffer_minutes,                   -- sin descanso entre citas
    hold_minutes = excluded.hold_minutes,                       -- el lugar se aparta 5 min
    max_active_appointments = excluded.max_active_appointments, -- máximo 2 citas activas por número
    cancellation_min_hours = excluded.cancellation_min_hours,   -- cancelar o mover hasta 2 h antes
    updated_at = now();

-- 2) CATÁLOGO (precio en centavos; la duración nunca se muestra al cliente)
insert into service (code, name, price_cents, currency, duration_minutes, is_active) values
    ('HAIRCUT', 'Corte de cabello',    15000, 'MXN', 30, true),
    ('BEARD',   'Arreglo de barba',    10000, 'MXN', 20, true),
    ('COMBO',   'Corte + barba',       22000, 'MXN', 45, true),
    ('TINTE',   'Tinte (desactivado)', 50000, 'MXN', 60, false)   -- inactivo: NO debe salir en el menú
on conflict (code) do update set
    name = excluded.name, price_cents = excluded.price_cents, currency = excluded.currency,
    duration_minutes = excluded.duration_minutes, is_active = excluded.is_active;

-- 3) HORARIO (0 = domingo ... 6 = sábado; día sin fila = cerrado)
insert into business_hours (weekday, opens_at, closes_at, break_starts_at, break_ends_at) values
    (1, '10:00', '20:00', '14:00', '15:00'),
    (2, '10:00', '20:00', '14:00', '15:00'),
    (3, '10:00', '20:00', '14:00', '15:00'),
    (4, '10:00', '20:00', '14:00', '15:00'),
    (5, '10:00', '20:00', '14:00', '15:00'),
    (6, '10:00', '18:00', null, null)
on conflict (weekday) do update set
    opens_at = excluded.opens_at, closes_at = excluded.closes_at,
    break_starts_at = excluded.break_starts_at, break_ends_at = excluded.break_ends_at;
delete from business_hours where weekday = 0;

-- 4) LIMPIEZA de datos de prueba anteriores (tu número y los clientes ficticios 5200000000xx)
create temp table _prueba on commit drop as
    select customer_id from customer where wa_number in (:'mi_numero', :'canonico') or wa_number like '5200000000__';
delete from appointment where customer_id in (select customer_id from _prueba);
delete from ai_usage where conversation_id in (select conversation_id from conversation where customer_id in (select customer_id from _prueba));
delete from conversation_message where conversation_id in (select conversation_id from conversation where customer_id in (select customer_id from _prueba));
delete from conversation where customer_id in (select customer_id from _prueba);
delete from blacklist_audit_log where blocked_customer_id in (select blocked_customer_id from blocked_customer where wa_number in (:'mi_numero', :'canonico'));
delete from blocked_customer where wa_number in (:'mi_numero', :'canonico');
delete from customer where customer_id in (select customer_id from _prueba);
delete from time_block where reason = 'PRUEBA: bloqueo manual';

-- 5) BLOQUEO MANUAL: dentro de 3 días 16:00-18:00 (esas horas no deben ofrecerse)
insert into time_block (starts_at, ends_at, reason)
select (((now() at time zone 'America/Mexico_City')::date + 3) + time '16:00') at time zone 'America/Mexico_City',
       (((now() at time zone 'America/Mexico_City')::date + 3) + time '18:00') at time zone 'America/Mexico_City',
       'PRUEBA: bloqueo manual';

-- 6) EMPALMES (OVERLAP) — cliente ficticio 520000000001 ocupa dia1: 10:00, 10:30, 11:00, 11:30 y 16:00 (cortes de 30 min)
insert into customer (wa_number, name) values ('520000000001', 'PRUEBA Ocupado') returning customer_id as ocupado \gset
insert into appointment (customer_id, service_id, status, starts_at, ends_at, price_cents_snapshot, currency_snapshot, duration_minutes_snapshot, customer_name_snapshot, confirmed_at)
select :ocupado, s.service_id, 'CONFIRMED', t.inicio, t.inicio + make_interval(mins => s.duration_minutes), s.price_cents, s.currency, s.duration_minutes, 'PRUEBA Ocupado', now()
from service s,
     (select ((:'dia1'::date + h) at time zone 'America/Mexico_City') as inicio
      from unnest(array[time '10:00', time '10:30', time '11:00', time '11:30', time '16:00']) as h) t
where s.code = 'HAIRCUT';

-- 7) DÍA LLENO — cliente ficticio 520000000002 ocupa dia2 completo (10:00 a 20:00, 20 cortes seguidos, sin respetar la comida a propósito)
insert into customer (wa_number, name) values ('520000000002', 'PRUEBA Dia Lleno') returning customer_id as lleno \gset
insert into appointment (customer_id, service_id, status, starts_at, ends_at, price_cents_snapshot, currency_snapshot, duration_minutes_snapshot, customer_name_snapshot, confirmed_at)
select :lleno, s.service_id, 'CONFIRMED', t.inicio, t.inicio + make_interval(mins => s.duration_minutes), s.price_cents, s.currency, s.duration_minutes, 'PRUEBA Dia Lleno', now()
from service s,
     (select ((:'dia2'::date + time '10:00') + (n * interval '30 minutes')) at time zone 'America/Mexico_City' as inicio
      from generate_series(0, 19) as n) t
where s.code = 'HAIRCUT';

-- 8) TU NÚMERO (solo si pasaste mi_numero)
\if :hay_numero
  \if :e_bloqueado
    insert into blocked_customer (wa_number, name, reason) values (:'canonico', 'Cliente de Prueba', 'PRUEBA: bloqueo para probar el aviso fijo');
  \else
    insert into customer (wa_number, name) values (:'mi_numero', 'Cliente de Prueba') returning customer_id as yo \gset
    -- una_cita y dos_citas: cita confirmada en dia1 a las 17:00 (+ una pasada completada que no sale en "Mis citas")
    \if :e_una
      insert into appointment (customer_id, service_id, status, starts_at, ends_at, price_cents_snapshot, currency_snapshot, duration_minutes_snapshot, customer_name_snapshot, confirmed_at)
      select :yo, s.service_id, 'CONFIRMED', ((:'dia1'::date + time '17:00') at time zone 'America/Mexico_City'),
             ((:'dia1'::date + time '17:00') at time zone 'America/Mexico_City') + make_interval(mins => s.duration_minutes),
             s.price_cents, s.currency, s.duration_minutes, 'Cliente de Prueba', now()
      from service s where s.code = 'HAIRCUT';
      insert into appointment (customer_id, service_id, status, starts_at, ends_at, price_cents_snapshot, currency_snapshot, duration_minutes_snapshot, customer_name_snapshot, confirmed_at)
      select :yo, s.service_id, 'COMPLETED', ((:'ayer'::date + time '11:00') at time zone 'America/Mexico_City'),
             ((:'ayer'::date + time '11:00') at time zone 'America/Mexico_City') + make_interval(mins => s.duration_minutes),
             s.price_cents, s.currency, s.duration_minutes, 'Cliente de Prueba', now() - interval '2 days'
      from service s where s.code = 'BEARD';
    \endif
    \if :e_dos
      insert into appointment (customer_id, service_id, status, starts_at, ends_at, price_cents_snapshot, currency_snapshot, duration_minutes_snapshot, customer_name_snapshot, confirmed_at)
      select :yo, s.service_id, 'CONFIRMED', t.inicio, t.inicio + make_interval(mins => s.duration_minutes),
             s.price_cents, s.currency, s.duration_minutes, 'Cliente de Prueba', now()
      from service s, unnest(array[((:'dia1'::date + time '17:00') at time zone 'America/Mexico_City'),
                                   ((:'dia1'::date + time '18:00') at time zone 'America/Mexico_City')]) as t(inicio)
      where s.code = 'HAIRCUT';
    \endif
    -- cita_proxima: empieza dentro de 30 a 90 min => ya no se puede cancelar ni mover (menos de 2 h)
    \if :e_proxima
      insert into appointment (customer_id, service_id, status, starts_at, ends_at, price_cents_snapshot, currency_snapshot, duration_minutes_snapshot, customer_name_snapshot, confirmed_at)
      select :yo, s.service_id, 'CONFIRMED', date_trunc('hour', now()) + interval '90 minutes',
             date_trunc('hour', now()) + interval '90 minutes' + make_interval(mins => s.duration_minutes),
             s.price_cents, s.currency, s.duration_minutes, 'Cliente de Prueba', now()
      from service s where s.code = 'HAIRCUT';
    \endif
  \endif
\endif

-- RESUMEN
\echo
\echo '=== Listo ===  dia1 (mañana hábil):' :dia1 '  dia2 (el siguiente):' :dia2
select s.code as servicio, (s.price_cents / 100.0)::numeric(10, 2) as precio_mxn, s.is_active as activo from service s order by s.service_id;
select c.name as cliente, s.name as servicio, a.status as estado,
       to_char(a.starts_at at time zone 'America/Mexico_City', 'YYYY-MM-DD HH24:MI') as empieza_hora_local
from appointment a join customer c using (customer_id) join service s using (service_id)
where c.wa_number <> '520000000002' and a.status = 'CONFIRMED' order by a.starts_at;
select count(*) as citas_dia_lleno from appointment a join customer c using (customer_id) where c.wa_number = '520000000002';
