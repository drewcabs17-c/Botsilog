-- Botsilog — orders & payments database (separate botsilog_* tables)
-- Run this WHOLE file once in Supabase Dashboard -> SQL Editor -> New query -> Run.
-- It reuses your existing Supabase project and your existing staff login
-- (the same email/password as Sibugay Staff Admin, with app_metadata role 'staff').
-- Safe to re-run: tables/policies are recreated idempotently and the menu
-- seed refreshes names/prices WITHOUT resetting live stock.

create extension if not exists pgcrypto;

-- ---------------------------------------------------------------- tables
create table if not exists public.botsilog_products (
  id          uuid primary key default gen_random_uuid(),
  sku         text not null unique check (char_length(sku) between 1 and 60),
  name        text not null check (char_length(name) between 1 and 160),
  description text not null default '' check (char_length(description) <= 500),
  category    text not null default 'More' check (char_length(category) between 1 and 60),
  price_cents integer not null check (price_cents >= 0 and price_cents <= 100000000),
  stock       integer not null default 0 check (stock >= 0 and stock <= 1000000),
  active      boolean not null default true,
  sort_order  integer not null default 0,
  image_url   text,
  created_at  timestamptz not null default now(),
  updated_at  timestamptz not null default now()
);

create table if not exists public.botsilog_customers (
  id         uuid primary key default gen_random_uuid(),
  name       text not null check (char_length(name) between 1 and 120),
  phone      text not null unique check (char_length(phone) between 7 and 30),
  address    text not null default '' check (char_length(address) <= 300),
  notes      text not null default '' check (char_length(notes) <= 300),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create sequence if not exists public.botsilog_order_seq start with 1;

create table if not exists public.botsilog_orders (
  id              uuid primary key default gen_random_uuid(),
  order_number    text not null unique,
  customer_id     uuid references public.botsilog_customers(id) on delete set null,
  customer_name   text not null check (char_length(customer_name) between 1 and 120),
  customer_phone  text not null check (char_length(customer_phone) between 7 and 30),
  fulfillment     text not null default 'pickup' check (fulfillment in ('pickup','delivery')),
  address         text not null default '' check (char_length(address) <= 300),
  note            text not null default '' check (char_length(note) <= 500),
  preferred_payment text not null default 'cash'
                  check (preferred_payment in ('cash','gcash','bank')),
  source          text not null default 'customer' check (source in ('customer','staff')),
  status          text not null default 'Pending'
                  check (status in ('Pending','Preparing','Ready','Completed','Cancelled')),
  total_cents     integer not null default 0 check (total_cents >= 0),
  created_at      timestamptz not null default now(),
  updated_at      timestamptz not null default now()
);

create table if not exists public.botsilog_order_items (
  id               uuid primary key default gen_random_uuid(),
  order_id         uuid not null references public.botsilog_orders(id) on delete cascade,
  product_id       uuid references public.botsilog_products(id) on delete set null,
  product_name     text not null check (char_length(product_name) between 1 and 160),
  unit_price_cents integer not null check (unit_price_cents >= 0),
  quantity         integer not null check (quantity between 1 and 999),
  created_at       timestamptz not null default now()
);

create table if not exists public.botsilog_payments (
  id           uuid primary key default gen_random_uuid(),
  order_id     uuid not null references public.botsilog_orders(id) on delete cascade,
  amount_cents integer not null check (amount_cents > 0),
  method       text not null check (method in ('cash','gcash','bank')),
  reference    text not null default '' check (char_length(reference) <= 120),
  note         text not null default '' check (char_length(note) <= 300),
  paid_at      timestamptz not null default now(),
  created_at   timestamptz not null default now()
);

create index if not exists botsilog_products_category_idx on public.botsilog_products (category, sort_order);
create index if not exists botsilog_orders_status_idx     on public.botsilog_orders (status, created_at desc);
create index if not exists botsilog_orders_phone_idx      on public.botsilog_orders (customer_phone);
create index if not exists botsilog_items_order_idx       on public.botsilog_order_items (order_id);
create index if not exists botsilog_payments_order_idx    on public.botsilog_payments (order_id, paid_at desc);

-- ------------------------------------------------------------ updated_at
create or replace function public.touch_updated_at()
returns trigger language plpgsql as $$
begin
  new.updated_at = now();
  return new;
end;
$$;

drop trigger if exists botsilog_products_touch on public.botsilog_products;
create trigger botsilog_products_touch before update on public.botsilog_products
  for each row execute function public.touch_updated_at();
drop trigger if exists botsilog_customers_touch on public.botsilog_customers;
create trigger botsilog_customers_touch before update on public.botsilog_customers
  for each row execute function public.touch_updated_at();
drop trigger if exists botsilog_orders_touch on public.botsilog_orders;
create trigger botsilog_orders_touch before update on public.botsilog_orders
  for each row execute function public.touch_updated_at();

-- ------------------------------------------------------------------- RLS
-- Staff = signed-in users whose app_metadata role is 'staff'
-- (same staff account already used for Sibugay).
alter table public.botsilog_products    enable row level security;
alter table public.botsilog_customers   enable row level security;
alter table public.botsilog_orders      enable row level security;
alter table public.botsilog_order_items enable row level security;
alter table public.botsilog_payments    enable row level security;

-- Guests may READ active menu items only. They cannot read orders,
-- customers, or payments; ordering/tracking go through the RPCs below.
drop policy if exists "guests can read active botsilog products" on public.botsilog_products;
create policy "guests can read active botsilog products"
  on public.botsilog_products for select
  to anon
  using (active = true);

-- Staff full access (Sibugay pattern: app_metadata role = staff).
drop policy if exists "staff can read botsilog_products" on public.botsilog_products;
create policy "staff can read botsilog_products" on public.botsilog_products for select to authenticated using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can insert botsilog_products" on public.botsilog_products;
create policy "staff can insert botsilog_products" on public.botsilog_products for insert to authenticated with check ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can update botsilog_products" on public.botsilog_products;
create policy "staff can update botsilog_products" on public.botsilog_products for update to authenticated using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff') with check ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can delete botsilog_products" on public.botsilog_products;
create policy "staff can delete botsilog_products" on public.botsilog_products for delete to authenticated using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can read botsilog_customers" on public.botsilog_customers;
create policy "staff can read botsilog_customers" on public.botsilog_customers for select to authenticated using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can insert botsilog_customers" on public.botsilog_customers;
create policy "staff can insert botsilog_customers" on public.botsilog_customers for insert to authenticated with check ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can update botsilog_customers" on public.botsilog_customers;
create policy "staff can update botsilog_customers" on public.botsilog_customers for update to authenticated using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff') with check ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can delete botsilog_customers" on public.botsilog_customers;
create policy "staff can delete botsilog_customers" on public.botsilog_customers for delete to authenticated using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can read botsilog_orders" on public.botsilog_orders;
create policy "staff can read botsilog_orders" on public.botsilog_orders for select to authenticated using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can insert botsilog_orders" on public.botsilog_orders;
create policy "staff can insert botsilog_orders" on public.botsilog_orders for insert to authenticated with check ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can update botsilog_orders" on public.botsilog_orders;
create policy "staff can update botsilog_orders" on public.botsilog_orders for update to authenticated using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff') with check ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can delete botsilog_orders" on public.botsilog_orders;
create policy "staff can delete botsilog_orders" on public.botsilog_orders for delete to authenticated using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can read botsilog_order_items" on public.botsilog_order_items;
create policy "staff can read botsilog_order_items" on public.botsilog_order_items for select to authenticated using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can insert botsilog_order_items" on public.botsilog_order_items;
create policy "staff can insert botsilog_order_items" on public.botsilog_order_items for insert to authenticated with check ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can update botsilog_order_items" on public.botsilog_order_items;
create policy "staff can update botsilog_order_items" on public.botsilog_order_items for update to authenticated using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff') with check ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can delete botsilog_order_items" on public.botsilog_order_items;
create policy "staff can delete botsilog_order_items" on public.botsilog_order_items for delete to authenticated using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can read botsilog_payments" on public.botsilog_payments;
create policy "staff can read botsilog_payments" on public.botsilog_payments for select to authenticated using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can insert botsilog_payments" on public.botsilog_payments;
create policy "staff can insert botsilog_payments" on public.botsilog_payments for insert to authenticated with check ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can update botsilog_payments" on public.botsilog_payments;
create policy "staff can update botsilog_payments" on public.botsilog_payments for update to authenticated using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff') with check ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');
drop policy if exists "staff can delete botsilog_payments" on public.botsilog_payments;
create policy "staff can delete botsilog_payments" on public.botsilog_payments for delete to authenticated using ((auth.jwt() -> 'app_metadata' ->> 'role') = 'staff');

-- ------------------------------------------------------------- place order
-- Guests order ONLY through this function. Prices and stock are validated
-- server-side from botsilog_products; the client cannot set its own prices.
create or replace function public.botsilog_place_order(
  p_customer_name text,
  p_phone         text,
  p_fulfillment   text,
  p_address       text,
  p_preferred_payment text,
  p_note          text,
  p_items         jsonb
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_customer_id uuid;
  v_order_id    uuid;
  v_order_number text;
  v_total       integer := 0;
  v_item        jsonb;
  v_product     record;
  v_qty         integer;
  v_seen        uuid[] := '{}';
begin
  if char_length(trim(coalesce(p_customer_name,''))) < 1 then
    raise exception 'Name is required';
  end if;
  if char_length(regexp_replace(coalesce(p_phone,''), '\D', '', 'g')) < 7 then
    raise exception 'A valid mobile number is required';
  end if;
  if p_fulfillment not in ('pickup','delivery') then
    raise exception 'Fulfillment must be pickup or delivery';
  end if;
  if p_fulfillment = 'delivery' and char_length(trim(coalesce(p_address,''))) < 5 then
    raise exception 'Delivery address is required';
  end if;
  if p_preferred_payment not in ('cash','gcash','bank') then
    raise exception 'Invalid payment method';
  end if;
  if p_items is null or jsonb_typeof(p_items) <> 'array'
     or jsonb_array_length(p_items) < 1 or jsonb_array_length(p_items) > 50 then
    raise exception 'Cart is empty or too large';
  end if;

  -- Validate every line and lock product rows before deducting stock.
  for v_item in select * from jsonb_array_elements(p_items)
  loop
    v_qty := coalesce((v_item ->> 'quantity')::integer, 0);
    if v_qty < 1 or v_qty > 99 then
      raise exception 'Invalid quantity';
    end if;
    select * into v_product
      from public.botsilog_products
     where id = (v_item ->> 'product_id')::uuid
     for update;
    if not found or not v_product.active then
      raise exception 'A menu item is no longer available';
    end if;
    if v_product.id = any(v_seen) then
      raise exception 'Duplicate menu item in cart';
    end if;
    v_seen := v_seen || v_product.id;
    if v_product.stock < v_qty then
      raise exception 'Not enough stock for %', v_product.name;
    end if;
    v_total := v_total + (v_product.price_cents * v_qty);
  end loop;

  insert into public.botsilog_customers (name, phone, address)
  values (trim(p_customer_name), trim(p_phone), coalesce(trim(p_address),''))
  on conflict (phone) do update
    set name = excluded.name,
        address = case when excluded.address <> '' then excluded.address
                       else public.botsilog_customers.address end
  returning id into v_customer_id;

  v_order_number := 'ORD-' || lpad(nextval('public.botsilog_order_seq')::text, 6, '0');

  insert into public.botsilog_orders
    (order_number, customer_id, customer_name, customer_phone, fulfillment,
     address, note, preferred_payment, source, status, total_cents)
  values
    (v_order_number, v_customer_id, trim(p_customer_name), trim(p_phone),
     p_fulfillment, coalesce(trim(p_address),''), coalesce(trim(p_note),''),
     p_preferred_payment, 'customer', 'Pending', v_total)
  returning id into v_order_id;

  for v_item in select * from jsonb_array_elements(p_items)
  loop
    v_qty := (v_item ->> 'quantity')::integer;
    select * into v_product from public.botsilog_products
     where id = (v_item ->> 'product_id')::uuid;
    insert into public.botsilog_order_items
      (order_id, product_id, product_name, unit_price_cents, quantity)
    values (v_order_id, v_product.id, v_product.name, v_product.price_cents, v_qty);
    update public.botsilog_products
       set stock = stock - v_qty
     where id = v_product.id;
  end loop;

  return jsonb_build_object(
    'order_number', v_order_number,
    'total_cents', v_total,
    'status', 'Pending'
  );
end;
$$;

revoke all on function public.botsilog_place_order(text,text,text,text,text,text,jsonb) from public;
grant execute on function public.botsilog_place_order(text,text,text,text,text,text,jsonb) to anon, authenticated;

-- ------------------------------------------------------------ track order
-- Requires BOTH the order number and the mobile number used at checkout.
-- Returns only that order's status/items/balance, nothing else.
create or replace function public.botsilog_track_order(
  p_order_number text,
  p_phone        text
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_order record;
  v_paid  integer;
  v_items jsonb;
begin
  select * into v_order
    from public.botsilog_orders
   where upper(order_number) = upper(trim(coalesce(p_order_number,'')))
     and right(regexp_replace(customer_phone, '\D', '', 'g'), 10)
       = right(regexp_replace(coalesce(p_phone,''), '\D', '', 'g'), 10)
   limit 1;
  if not found then
    return null;
  end if;
  select coalesce(sum(amount_cents),0) into v_paid
    from public.botsilog_payments where order_id = v_order.id;
  select coalesce(jsonb_agg(jsonb_build_object(
           'product_name', product_name,
           'unit_price_cents', unit_price_cents,
           'quantity', quantity) order by created_at), '[]'::jsonb)
    into v_items
    from public.botsilog_order_items where order_id = v_order.id;
  return jsonb_build_object(
    'order_number', v_order.order_number,
    'status', v_order.status,
    'fulfillment', v_order.fulfillment,
    'preferred_payment', v_order.preferred_payment,
    'total_cents', v_order.total_cents,
    'paid_cents', v_paid,
    'balance_cents', greatest(v_order.total_cents - v_paid, 0),
    'items', v_items,
    'created_at', v_order.created_at
  );
end;
$$;

revoke all on function public.botsilog_track_order(text,text) from public;
grant execute on function public.botsilog_track_order(text,text) to anon, authenticated;

-- ----------------------------------------------------------------- grants
-- Row Level Security above still decides which rows each role can touch.
grant usage on schema public to anon, authenticated;
grant select on public.botsilog_products to anon;
grant select, insert, update, delete on public.botsilog_products    to authenticated;
grant select, insert, update, delete on public.botsilog_customers   to authenticated;
grant select, insert, update, delete on public.botsilog_orders      to authenticated;
grant select, insert, update, delete on public.botsilog_order_items to authenticated;
grant select, insert, update, delete on public.botsilog_payments    to authenticated;
grant usage, select on sequence public.botsilog_order_seq to authenticated;

-- -------------------------------------------------------------- menu seed
insert into public.botsilog_products (sku, name, description, category, price_cents, stock, active, sort_order) values
  ('BOT-SILOG-01', 'Bangus Silog', 'Served with garlic rice and fried egg • NEW', 'Silog Meals', 14900, 20, true, 1),
  ('BOT-SILOG-02', 'Bacon Silog', 'Served with garlic rice and fried egg', 'Silog Meals', 14900, 20, true, 2),
  ('BOT-SILOG-03', 'Beef Tapa Silog', 'Served with garlic rice and fried egg', 'Silog Meals', 14900, 20, true, 3),
  ('BOT-SILOG-04', 'Chicken Poppers Silog', 'Served with garlic rice and fried egg • Flavors: BangBang, Buffalo, Garlic Parmesan, Teriyaki', 'Silog Meals', 14900, 20, true, 4),
  ('BOT-SILOG-05', 'Chorizo Bungkag Silog', 'Served with garlic rice and fried egg', 'Silog Meals', 12900, 20, true, 5),
  ('BOT-SILOG-06', 'Lumpia Shanghai Silog', 'Served with garlic rice and fried egg', 'Silog Meals', 11900, 20, true, 6),
  ('BOT-SILOG-07', 'Burger Steak Silog', 'Served with garlic rice and fried egg • NEW', 'Silog Meals', 11900, 20, true, 7),
  ('BOT-SILOG-08', 'Longganisa Silog', 'Served with garlic rice and fried egg • NEW', 'Silog Meals', 13900, 20, true, 8),
  ('BOT-SILOG-09', 'Corned Beef Silog', 'Served with garlic rice and fried egg', 'Silog Meals', 12900, 20, true, 9),
  ('BOT-SILOG-10', 'Hungarian Silog', 'Served with garlic rice and fried egg', 'Silog Meals', 12900, 20, true, 10),
  ('BOT-SILOG-11', 'Pork Chop Silog', 'Served with garlic rice and fried egg • Marinated / Breaded', 'Silog Meals', 14900, 20, true, 11),
  ('BOT-SILOG-12', 'Spam Silog', 'Served with garlic rice and fried egg', 'Silog Meals', 13900, 20, true, 12),
  ('BOT-SILOG-13', 'Sisig Silog', 'Served with garlic rice and fried egg', 'Silog Meals', 14900, 20, true, 13),
  ('BOT-SILOG-14', 'Tocino Silog', 'Served with garlic rice and fried egg', 'Silog Meals', 12900, 20, true, 14),
  ('BOT-SOLO-01', 'Buldak Samyang + Fried Egg + Spam (Plain)', '', 'Solo Meals', 17900, 20, true, 15),
  ('BOT-SOLO-02', 'Buldak Samyang + Fried Egg + Spam (Creamy)', '', 'Solo Meals', 19900, 20, true, 16),
  ('BOT-SOLO-03', 'Pancit Canton (Without Egg)', '', 'Solo Meals', 3900, 20, true, 17),
  ('BOT-SOLO-04', 'Pancit Canton (With Egg)', '', 'Solo Meals', 5900, 20, true, 18),
  ('BOT-SOLO-05', 'Pancit Canton (With Egg + Spam)', '', 'Solo Meals', 8900, 20, true, 19),
  ('BOT-SOLO-06', 'Jin Ramen w/ Egg', 'Choices: Mild / Spicy • NEW', 'Solo Meals', 11900, 20, true, 20),
  ('BOT-SIDE-01', 'Botsilog Sisig', '', 'Sides', 19900, 20, true, 21),
  ('BOT-SIDE-02', 'Chicken Poppers', 'Flavors: Original, BangBang, Buffalo, Garlic Parmesan, Teriyaki', 'Sides', 9900, 20, true, 22),
  ('BOT-SIDE-03', 'Lumpia Shanghai', 'NEW', 'Sides', 9900, 20, true, 23),
  ('BOT-ADD-01', 'Rice', '', 'Add-ons', 1900, 20, true, 24),
  ('BOT-ADD-02', 'Egg', '', 'Add-ons', 1900, 20, true, 25),
  ('BOT-ADD-03', 'Siomai (3pcs)', '', 'Add-ons', 8900, 20, true, 26),
  ('BOT-ADD-04', 'Cheesy Crinkle Fries', 'NEW', 'Add-ons', 9900, 20, true, 27),
  ('BOT-DRINK-01', 'Bottled Water', '', 'Drinks', 2000, 20, true, 28),
  ('BOT-DRINK-02', 'Coke Mismo', 'Soft Drinks', 'Drinks', 2500, 20, true, 29),
  ('BOT-DRINK-03', 'Royal Mismo', 'Soft Drinks', 'Drinks', 2500, 20, true, 30),
  ('BOT-DRINK-04', 'Sprite Mismo', 'Soft Drinks', 'Drinks', 2500, 20, true, 31),
  ('BOT-DESSERT-01', 'Ube Halo Halo', '', 'Cold Desserts', 9900, 20, true, 32),
  ('BOT-DESSERT-02', 'Mais Con Yelo', '', 'Cold Desserts', 9900, 20, true, 33),
  ('BOT-DESSERT-03', 'Mango Delight', '', 'Cold Desserts', 9900, 20, true, 34),
  ('BOT-MORE-01', 'French Fries', 'Flavors: Cheese, BBQ, Sour & Cream', 'More', 5500, 19, true, 35),
  ('BOT-MORE-02', 'Pork Sisig', 'Regular/Spicy add 10 Pesos', 'More', 12000, 19, true, 36),
  ('BOT-MORE-03', 'Regular Burger', 'Delicious Beef Fatty Burger', 'More', 4500, 19, true, 37)
on conflict (sku) do update set
  name = excluded.name,
  description = excluded.description,
  category = excluded.category,
  price_cents = excluded.price_cents,
  sort_order = excluded.sort_order;
-- Note: re-running does NOT reset stock or active, so live inventory is preserved.

-- ------------------------------------------- staff status change / delete
-- Cancelling returns stock; reopening a cancelled order deducts it again.
create or replace function public.botsilog_set_order_status(
  p_order_id uuid,
  p_status   text
)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
  v_order record;
  v_item  record;
begin
  if coalesce(auth.jwt() -> 'app_metadata' ->> 'role','') <> 'staff' then
    raise exception 'Staff only';
  end if;
  if p_status not in ('Pending','Preparing','Ready','Completed','Cancelled') then
    raise exception 'Invalid status';
  end if;
  select * into v_order from public.botsilog_orders where id = p_order_id for update;
  if not found then raise exception 'Order not found'; end if;
  if v_order.status <> 'Cancelled' and p_status = 'Cancelled' then
    for v_item in select * from public.botsilog_order_items where order_id = p_order_id
    loop
      update public.botsilog_products set stock = stock + v_item.quantity
       where id = v_item.product_id;
    end loop;
  elsif v_order.status = 'Cancelled' and p_status <> 'Cancelled' then
    for v_item in select * from public.botsilog_order_items where order_id = p_order_id
    loop
      update public.botsilog_products set stock = greatest(stock - v_item.quantity, 0)
       where id = v_item.product_id;
    end loop;
  end if;
  update public.botsilog_orders set status = p_status where id = p_order_id;
end;
$$;

revoke all on function public.botsilog_set_order_status(uuid,text) from public;
grant execute on function public.botsilog_set_order_status(uuid,text) to authenticated;

create or replace function public.botsilog_delete_order(p_order_id uuid)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
  v_order record;
  v_item  record;
begin
  if coalesce(auth.jwt() -> 'app_metadata' ->> 'role','') <> 'staff' then
    raise exception 'Staff only';
  end if;
  select * into v_order from public.botsilog_orders where id = p_order_id for update;
  if not found then raise exception 'Order not found'; end if;
  if v_order.status <> 'Cancelled' then
    for v_item in select * from public.botsilog_order_items where order_id = p_order_id
    loop
      update public.botsilog_products set stock = stock + v_item.quantity
       where id = v_item.product_id;
    end loop;
  end if;
  delete from public.botsilog_orders where id = p_order_id;
end;
$$;

revoke all on function public.botsilog_delete_order(uuid) from public;
grant execute on function public.botsilog_delete_order(uuid) to authenticated;

-- Menu photos: also run botsilog-image-setup.sql once (storage bucket +
-- policies). The alter below keeps older databases in sync on re-run.
alter table public.botsilog_products add column if not exists image_url text;
