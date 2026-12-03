-- بذور اختبار سكربتات supabase/maintenance (محلي فقط): محل اختبار SMOKE TEST ومحل حقيقي WIPE ME، بكل أنواع البيانات.
insert into auth.users (id, email, aud, role) values
  ('aaaaaaaa-0000-0000-0000-000000000001', 'smoke.m1@example.com', 'authenticated', 'authenticated'),
  ('aaaaaaaa-0000-0000-0000-000000000002', 'real.m2@example.com',  'authenticated', 'authenticated');
select app.bootstrap_first_manager('smoke.m1@example.com', 'SMOKE TEST', 'S');
select app.bootstrap_first_manager('real.m2@example.com',  'WIPE ME', 'R');

do $$
declare s record;
begin
  for s in select id, name from app.shops where name in ('SMOKE TEST', 'WIPE ME') loop
    insert into app.products (id, shop_id, name, updated_at) values (gen_random_uuid(), s.id, 'p-' || s.name, 1);
    insert into app.customers (id, shop_id, name, updated_at) values (gen_random_uuid(), s.id, 'c-' || s.name, 1);
    insert into app.trucks (id, shop_id, arrived_on, updated_at) values (gen_random_uuid(), s.id, current_date, 1);
    insert into app.transactions (id, shop_id, type, product_id, qty, price, date, updated_at, customer_id)
      select gen_random_uuid(), s.id, 'sell', p.id, 1, 1, current_date, 1, c.id
        from app.products p, app.customers c where p.shop_id = s.id and c.shop_id = s.id;
    insert into app.payments (id, shop_id, customer_id, amount, date, updated_at)
      select gen_random_uuid(), s.id, c.id, 1, current_date, 1 from app.customers c where c.shop_id = s.id;
    insert into app.outbound_messages (id, shop_id, kind, updated_at)
      select gen_random_uuid(), s.id, 'custom', 1 from app.customers c where c.shop_id = s.id;
    insert into app.devices (id, shop_id, code) values (gen_random_uuid(), s.id, 'A');
    update app.products set name = name || '!', updated_at = 2 where shop_id = s.id;  -- يولّد سجل تدقيق
  end loop;
  update app.shops set settings = jsonb_build_object('reminders', jsonb_build_object('last_run_on', '2020-01-01', 'hour_local', 8))
   where name = 'WIPE ME';
end $$;
