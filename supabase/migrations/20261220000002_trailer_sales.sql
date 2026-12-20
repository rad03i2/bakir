-- Allow a sale to identify the truck that supplied its stock.
-- Additive semantics only: no existing records are deleted or updated.
alter table app.transactions drop constraint if exists tx_truck_only_buy;

create or replace function app.guard_trailer_sale() returns trigger
language plpgsql set search_path = '' as $$
declare
  k record;
  v_bought numeric;
  v_sold numeric;
  old_truck uuid;
  old_product uuid;
begin
  if tg_op = 'UPDATE' then
    old_truck := old.truck_id;
    old_product := old.product_id;
  end if;
  -- Serialize the two affected product stock pools in a stable order.
  for k in select distinct x.product_id
    from (values (new.product_id), (old_product)) x(product_id)
    where x.product_id is not null order by x.product_id
  loop
    perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(new.shop_id::text || ':' || k.product_id::text, 0));
  end loop;

  for k in select distinct x.truck_id, x.product_id
    from (values (new.truck_id,new.product_id),(old_truck,old_product)) x(truck_id,product_id)
    where x.truck_id is not null
  loop
    select coalesce(sum(qty) filter(where type='buy'),0), coalesce(sum(qty) filter(where type='sell'),0)
    into v_bought,v_sold
    from app.transactions
    where shop_id=new.shop_id and product_id=k.product_id and truck_id=k.truck_id
      and not deleted and id<>new.id;
    if not new.deleted and new.truck_id=k.truck_id and new.product_id=k.product_id then
      if new.type='buy' then v_bought := v_bought+new.qty;
      else v_sold := v_sold+new.qty; end if;
    end if;
    if v_sold>v_bought then
      raise exception 'invalid: trailer_stock_insufficient' using errcode='23514';
    end if;
  end loop;
  return new;
end $$;

drop trigger if exists guard_trailer_sale on app.transactions;
create trigger guard_trailer_sale before insert or update of truck_id, product_id, qty, deleted
on app.transactions for each row execute function app.guard_trailer_sale();
