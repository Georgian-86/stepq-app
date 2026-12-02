-- Dec 3: paying for StepQ with Razorpay (Android). Prices, in rupees:
--
--   * StepQ Pro: ₹99 a month, or ₹899 a year (shown against ₹1,188, 24% off). Razorpay
--     Subscriptions renew it; Pro lasts while the subscription is paid up.
--   * Hosting a QRun: still only for Pro members an admin approved as hosts (and StepQ's own
--     admins). Each approved host posts one QRun a month for free (`free_qruns`, editable in the
--     admin panel); each one after that is ₹99.
--   * Restoring a streak: once the month's free restores (`streak_restores`) are used, each
--     extra restore is ₹10.
--
-- How a payment becomes something in the app:
--   1. The app asks the `razorpay-checkout` Edge Function for an order (or a subscription). The
--      function reads the price from app.price_list, never from the phone, creates it at
--      Razorpay and records it here with app.razorpay_record_order().
--   2. Razorpay's checkout opens inside the app. When it finishes, the app sends the signed
--      result back to the function, which checks Razorpay's signature with the secret key and
--      asks Razorpay that the payment really went through for the right amount.
--   3. Only then app.razorpay_mark_paid() grants it: a credit (QRun hosting or streak restore),
--      or Pro until the end of the paid period. The `razorpay-webhook` function does the same
--      from Razorpay's side, so a payment still counts if the app closes halfway, and it keeps
--      Pro in step with renewals, failures and cancellations.
--
-- Nobody can write any of this from the app: the tables have no write grants and the functions
-- that change them run only with the service role, which lives in the Edge Functions. Members
-- read their own rows; admins (stepq.is_admin()) read every row from the dashboard.
--
-- Additive and safe to re-run. It adds tables, functions and policies, and seeds the price list
-- and the `free_qruns` limit once. No existing row is changed.

-- ---------------------------------------------------------------------------------------
-- Prices
-- ---------------------------------------------------------------------------------------
create table if not exists app.price_list (
  product text primary key check (product in ('pro_monthly', 'pro_yearly', 'qrun_hosting', 'streak_restore')),
  label text not null,
  -- In paise (₹1 = 100 paise), as Razorpay counts.
  amount_paise integer not null check (amount_paise between 100 and 10000000),
  -- The struck-through price shown next to it, if any (₹1,188 for a year of Pro).
  compare_at_paise integer check (compare_at_paise is null or compare_at_paise > amount_paise),
  kind text not null check (kind in ('subscription', 'one_time')),
  -- Pro subscriptions: how long one payment lasts.
  period_months integer check (period_months in (1, 12)),
  sort integer not null default 100,
  updated_at timestamptz not null default now(),
  updated_by uuid,
  check ((kind = 'subscription') = (period_months is not null))
);

insert into app.price_list (product, label, amount_paise, compare_at_paise, kind, period_months, sort) values
  ('pro_monthly',    'StepQ Pro, monthly',     9900,  null,   'subscription', 1,  10),
  ('pro_yearly',     'StepQ Pro, yearly',      89900, 118800, 'subscription', 12, 20),
  ('qrun_hosting',   'Host one more QRun',     9900,  null,   'one_time',     null, 30),
  ('streak_restore', 'Restore one streak',     1000,  null,   'one_time',     null, 40)
on conflict (product) do nothing;

alter table app.price_list enable row level security;
alter table app.price_list force row level security;
revoke all on app.price_list from public, anon, authenticated;
grant select on app.price_list to authenticated;
drop policy if exists price_list_read on app.price_list;
create policy price_list_read on app.price_list for select to authenticated using (true);

-- One free QRun a month for approved hosts; admins can change it in "Pro & limits".
insert into app.plan_features (key, label, kind, free_value, pro_value, unit, sort) values
  ('free_qruns', 'QRuns approved hosts post free', 'limit', 1, 1, 'a month', 35)
on conflict (key) do nothing;

-- ---------------------------------------------------------------------------------------
-- Credits: paid QRun hostings and streak restores not used yet
-- ---------------------------------------------------------------------------------------
create table if not exists app.credits (
  user_id uuid not null references app.profiles (id) on delete cascade,
  kind text not null check (kind in ('qrun_hosting', 'streak_restore')),
  balance integer not null default 0 check (balance >= 0),
  updated_at timestamptz not null default now(),
  primary key (user_id, kind)
);
alter table app.credits enable row level security;
alter table app.credits force row level security;
revoke all on app.credits from public, anon, authenticated;
grant select on app.credits to authenticated;
drop policy if exists credits_read on app.credits;
create policy credits_read on app.credits for select to authenticated using (user_id = auth.uid());

-- ---------------------------------------------------------------------------------------
-- Payments: one row per Razorpay order, and one per Pro charge (first and every renewal)
-- ---------------------------------------------------------------------------------------
create table if not exists app.payments (
  id uuid primary key default gen_random_uuid(),
  -- Kept when the account is deleted: payment records are needed for accounts and tax.
  user_id uuid references app.profiles (id) on delete set null,
  product text not null references app.price_list (product),
  quantity integer not null default 1 check (quantity between 1 and 10),
  amount_paise integer not null check (amount_paise > 0),
  currency text not null default 'INR' check (currency = 'INR'),
  razorpay_order_id text unique,
  razorpay_subscription_id text,
  razorpay_payment_id text unique,
  status text not null default 'created' check (status in ('created', 'paid', 'failed', 'refunded')),
  -- Test-mode keys (rzp_test_…) or live ones, so test payments never count as revenue.
  live boolean not null default false,
  error text check (char_length(error) <= 500),
  created_at timestamptz not null default now(),
  paid_at timestamptz,
  updated_at timestamptz not null default now(),
  check (razorpay_order_id is not null or razorpay_subscription_id is not null)
);
create index if not exists payments_user_idx on app.payments (user_id, created_at desc);
create index if not exists payments_subscription_idx on app.payments (razorpay_subscription_id);
create index if not exists payments_created_idx on app.payments (created_at desc);

alter table app.payments enable row level security;
alter table app.payments force row level security;
revoke all on app.payments from public, anon, authenticated;
grant select on app.payments to authenticated;
drop policy if exists payments_read on app.payments;
create policy payments_read on app.payments for select to authenticated using (user_id = auth.uid());

-- Pro bought with Razorpay. Pro lasts while one of these is in force.
create table if not exists app.razorpay_subscriptions (
  subscription_id text primary key,
  user_id uuid references app.profiles (id) on delete set null,
  product text not null check (product in ('pro_monthly', 'pro_yearly')),
  plan_id text not null,
  -- Razorpay's status: created, authenticated, active, pending, halted, cancelled, completed,
  -- expired or paused.
  status text not null default 'created',
  -- The end of the period paid for. Pro lasts until then.
  current_end timestamptz,
  -- The member asked to stop renewing; Pro still lasts until current_end.
  cancel_at_period_end boolean not null default false,
  live boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists razorpay_subscriptions_user_idx on app.razorpay_subscriptions (user_id);
alter table app.razorpay_subscriptions enable row level security;
alter table app.razorpay_subscriptions force row level security;
revoke all on app.razorpay_subscriptions from public, anon, authenticated;
grant select on app.razorpay_subscriptions to authenticated;
drop policy if exists razorpay_subscriptions_read on app.razorpay_subscriptions;
create policy razorpay_subscriptions_read on app.razorpay_subscriptions for select to authenticated
  using (user_id = auth.uid());

-- Webhook deliveries already handled, so a retried delivery never grants twice.
create table if not exists app.razorpay_events (
  event_id text primary key,
  event text not null,
  received_at timestamptz not null default now()
);
alter table app.razorpay_events enable row level security;
revoke all on app.razorpay_events from public, anon, authenticated;

-- Admins read everything from the dashboard.
do $$
declare t text;
begin
  if to_regprocedure('stepq.is_admin()') is not null then
    foreach t in array array['price_list', 'credits', 'payments', 'razorpay_subscriptions', 'razorpay_events'] loop
      execute format('drop policy if exists admins_read on app.%I', t);
      execute format('create policy admins_read on app.%I for select to authenticated using (stepq.is_admin())', t);
    end loop;
    grant select on app.razorpay_events to authenticated;
  end if;
end $$;

-- Restores and QRuns paid for with a credit, for the records.
alter table app.streak_restores add column if not exists paid boolean not null default false;
alter table app.usage_events drop constraint if exists usage_events_kind_check;
alter table app.usage_events add constraint usage_events_kind_check
  check (kind in ('community_post', 'qrun_hosted', 'qrun_hosted_paid'));

-- Pro can now also come from Razorpay.
alter table app.profiles drop constraint if exists profiles_pro_source_check;
alter table app.profiles add constraint profiles_pro_source_check
  check (pro_source in ('admin', 'app_store', 'razorpay'));

-- ---------------------------------------------------------------------------------------
-- Paid Pro: one place that decides it from every store
-- ---------------------------------------------------------------------------------------
-- Sets p_user's plan from their App Store and Razorpay subscriptions. Pro an admin gave is never
-- taken away here. Returns the plan now in force.
create or replace function app.refresh_paid_plan(p_user uuid) returns text
language plpgsql volatile security definer set search_path = ''
as $$
declare
  p app.profiles%rowtype;
  store_active boolean;
  rzp_active boolean;
begin
  select * into p from app.profiles where id = p_user;
  if not found then
    return null;
  end if;
  select exists (
    select 1 from app.store_subscriptions
    where user_id = p_user and revoked_at is null and expires_at > now()
  ) into store_active;
  select exists (
    select 1 from app.razorpay_subscriptions
    where user_id = p_user and current_end > now()
      and (status not in ('halted', 'cancelled', 'completed', 'expired')
           -- Stopped renewing at the member's request: still runs to the end of what was paid for.
           or (status = 'cancelled' and cancel_at_period_end))
  ) into rzp_active;

  -- Tells app.mark_admin_pro_source() that this plan change comes from a store.
  perform set_config('stepq.store_sync', 'on', true);
  if (store_active or rzp_active) and p.plan <> 'pro' then
    update app.profiles
    set plan = 'pro', pro_since = coalesce(pro_since, now()),
        pro_source = case when rzp_active then 'razorpay' else 'app_store' end
    where id = p_user;
  elsif p.plan = 'pro' and p.pro_source in ('app_store', 'razorpay') then
    if store_active or rzp_active then
      update app.profiles set pro_source = case when rzp_active then 'razorpay' else 'app_store' end
      where id = p_user;
    else
      update app.profiles set plan = 'free', pro_since = null, pro_source = null where id = p_user;
      -- Drop what Free doesn't include, as app.admin_set_member does.
      update app.profiles
      set theme = case when app.has_feature(id, 'change_theme') then theme else 'leaf' end,
          photo_path = case when app.has_feature(id, 'upload_photo') then photo_path end,
          bff_id = case when app.has_feature(id, 'pin_bff') then bff_id end,
          qrun_host = qrun_host and app.has_feature(id, 'plan_qrun')
      where id = p_user;
    end if;
  end if;
  perform set_config('stepq.store_sync', 'off', true);
  return (select plan from app.profiles where id = p_user);
end $$;
revoke all on function app.refresh_paid_plan(uuid) from public, anon, authenticated;

-- The App Store path now goes through app.refresh_paid_plan() too, so a lapsed App Store
-- subscription never ends Pro that Razorpay still pays for (and the other way round).
create or replace function app.apply_store_subscription(
  p_user uuid,
  p_original_transaction_id text,
  p_product_id text,
  p_environment text,
  p_expires_at timestamptz,
  p_revoked_at timestamptz default null,
  p_auto_renew boolean default null
) returns text
language plpgsql volatile security definer set search_path = ''
as $$
declare
  owner_id uuid;
begin
  if not exists (select 1 from app.profiles where id = p_user) then
    raise exception 'Finish setting up your profile first.' using errcode = 'P0002';
  end if;
  select user_id into owner_id from app.store_subscriptions where original_transaction_id = p_original_transaction_id;
  if owner_id is not null and owner_id <> p_user then
    raise exception 'This App Store subscription belongs to another StepQ account.' using errcode = '42501';
  end if;

  insert into app.store_subscriptions as s
    (original_transaction_id, user_id, product_id, environment, expires_at, revoked_at, auto_renew)
  values (p_original_transaction_id, p_user, p_product_id, p_environment, p_expires_at, p_revoked_at, p_auto_renew)
  on conflict (original_transaction_id) do update
    set product_id = excluded.product_id,
        environment = excluded.environment,
        -- Notifications can arrive out of order: never move the end date backwards unless revoked.
        expires_at = case when excluded.revoked_at is not null then excluded.expires_at
                          else greatest(s.expires_at, excluded.expires_at) end,
        revoked_at = excluded.revoked_at,
        auto_renew = coalesce(excluded.auto_renew, s.auto_renew),
        updated_at = now();

  return app.refresh_paid_plan(p_user);
end $$;
revoke all on function app.apply_store_subscription(uuid, text, text, text, timestamptz, timestamptz, boolean)
  from public, anon, authenticated;

-- Ends paid Pro whose period ran out without a renewal (a missed webhook, an App Store
-- subscription Apple never told us about). Runs daily when pg_cron is on (see below).
create or replace function app.expire_lapsed_pro() returns integer
language plpgsql volatile security definer set search_path = ''
as $$
declare
  u uuid;
  n integer := 0;
begin
  for u in
    select id from app.profiles where plan = 'pro' and pro_source in ('app_store', 'razorpay')
  loop
    if app.refresh_paid_plan(u) = 'free' then
      n := n + 1;
    end if;
  end loop;
  return n;
end $$;
revoke all on function app.expire_lapsed_pro() from public, anon, authenticated;

-- ---------------------------------------------------------------------------------------
-- Called only by the Razorpay Edge Functions, with the service role
-- ---------------------------------------------------------------------------------------
-- Records an order (one-time) or a subscription (Pro) the function just created at Razorpay.
create or replace function app.razorpay_record_order(
  p_user uuid,
  p_product text,
  p_quantity integer,
  p_amount_paise integer,
  p_order_id text,
  p_subscription_id text,
  p_plan_id text,
  p_live boolean
) returns uuid
language plpgsql volatile security definer set search_path = ''
as $$
declare
  pr app.price_list%rowtype;
  new_id uuid;
begin
  select * into pr from app.price_list where product = p_product;
  if not found then
    raise exception 'Unknown product %.', p_product using errcode = '22023';
  end if;
  if p_amount_paise <> pr.amount_paise * p_quantity then
    raise exception 'The amount doesn''t match the price list.' using errcode = '22023';
  end if;
  if pr.kind = 'subscription' then
    if p_subscription_id is null or p_plan_id is null then
      raise exception 'Pro needs a subscription.' using errcode = '22023';
    end if;
    insert into app.razorpay_subscriptions (subscription_id, user_id, product, plan_id, live)
    values (p_subscription_id, p_user, p_product, p_plan_id, p_live);
  elsif p_order_id is null then
    raise exception 'A one-time payment needs an order.' using errcode = '22023';
  end if;
  insert into app.payments (user_id, product, quantity, amount_paise, razorpay_order_id, razorpay_subscription_id, live)
  values (p_user, p_product, p_quantity, p_amount_paise, p_order_id, p_subscription_id, p_live)
  returning id into new_id;
  return new_id;
end $$;

-- A one-time payment went through (checked against Razorpay by the caller). Grants its
-- credits once, however many times it is called. Returns what the member has now.
create or replace function app.razorpay_mark_paid(
  p_order_id text,
  p_payment_id text,
  p_amount_paise integer
) returns jsonb
language plpgsql volatile security definer set search_path = ''
as $$
declare
  pay app.payments%rowtype;
  credit_kind text;
begin
  select * into pay from app.payments where razorpay_order_id = p_order_id for update;
  if not found then
    raise exception 'No order %.', p_order_id using errcode = 'P0002';
  end if;
  if pay.razorpay_subscription_id is not null then
    raise exception 'Pro payments go through app.razorpay_apply_subscription.' using errcode = '22023';
  end if;
  if p_amount_paise is distinct from pay.amount_paise then
    raise exception 'Paid % paise, expected %.', p_amount_paise, pay.amount_paise using errcode = '22023';
  end if;
  if pay.status in ('paid', 'refunded') then
    if pay.razorpay_payment_id is distinct from p_payment_id then
      -- A second payment for an order already paid: Razorpay refunds or we do; never grant twice.
      raise exception 'This order is already paid.' using errcode = '23505';
    end if;
  else
    credit_kind := pay.product; -- 'qrun_hosting' or 'streak_restore'
    update app.payments
    set status = 'paid', razorpay_payment_id = p_payment_id, paid_at = now(), updated_at = now(), error = null
    where id = pay.id;
    if pay.user_id is not null then
      insert into app.credits as c (user_id, kind, balance) values (pay.user_id, credit_kind, pay.quantity)
      on conflict (user_id, kind) do update set balance = c.balance + excluded.balance, updated_at = now();
    end if;
  end if;
  return jsonb_build_object(
    'product', pay.product,
    'credits', (select coalesce(jsonb_object_agg(kind, balance), '{}'::jsonb) from app.credits where user_id = pay.user_id)
  );
end $$;

-- A Pro subscription changed at Razorpay (or was paid for). Records it, records the charge
-- [p_payment_id] once, and updates the member's plan. Returns the plan now in force.
create or replace function app.razorpay_apply_subscription(
  p_subscription_id text,
  p_status text,
  p_current_end timestamptz,
  p_payment_id text default null,
  p_amount_paise integer default null,
  p_cancel_at_period_end boolean default null
) returns text
language plpgsql volatile security definer set search_path = ''
as $$
declare
  sub app.razorpay_subscriptions%rowtype;
  first_row uuid;
begin
  select * into sub from app.razorpay_subscriptions where subscription_id = p_subscription_id for update;
  if not found then
    raise exception 'No subscription %.', p_subscription_id using errcode = 'P0002';
  end if;
  update app.razorpay_subscriptions
  set status = coalesce(p_status, status),
      -- Webhooks can arrive out of order: the paid-up date only moves forward.
      current_end = case when p_current_end is null then current_end
                         else greatest(current_end, p_current_end) end,
      cancel_at_period_end = coalesce(p_cancel_at_period_end, cancel_at_period_end),
      updated_at = now()
  where subscription_id = p_subscription_id;

  if p_payment_id is not null and not exists (select 1 from app.payments where razorpay_payment_id = p_payment_id) then
    -- The first charge fills the row made with the subscription; renewals get a row each.
    select id into first_row from app.payments
    where razorpay_subscription_id = p_subscription_id and status = 'created'
    order by created_at limit 1;
    if first_row is not null then
      update app.payments
      set status = 'paid', razorpay_payment_id = p_payment_id, paid_at = now(), updated_at = now(),
          amount_paise = coalesce(p_amount_paise, amount_paise)
      where id = first_row;
    else
      insert into app.payments (user_id, product, amount_paise, razorpay_subscription_id, razorpay_payment_id, status, live, paid_at)
      values (sub.user_id, sub.product,
              coalesce(p_amount_paise, (select amount_paise from app.price_list where product = sub.product)),
              p_subscription_id, p_payment_id, 'paid', sub.live, now());
    end if;
  end if;

  if sub.user_id is null then
    return null;
  end if;
  return app.refresh_paid_plan(sub.user_id);
end $$;

-- A payment failed: noted on the order so the dashboard shows it. Never takes anything away.
create or replace function app.razorpay_mark_failed(p_order_id text, p_payment_id text, p_error text)
returns void
language sql volatile security definer set search_path = ''
as $$
  update app.payments
  set status = 'failed', error = left(p_error, 500), updated_at = now()
  where razorpay_order_id = p_order_id and status = 'created';
$$;

-- A payment was refunded: marked, and any credits it bought that are still unused go back.
create or replace function app.razorpay_mark_refunded(p_payment_id text) returns void
language plpgsql volatile security definer set search_path = ''
as $$
declare
  pay app.payments%rowtype;
begin
  select * into pay from app.payments where razorpay_payment_id = p_payment_id for update;
  if not found or pay.status = 'refunded' then
    return;
  end if;
  update app.payments set status = 'refunded', updated_at = now() where id = pay.id;
  if pay.user_id is not null and pay.product in ('qrun_hosting', 'streak_restore') then
    update app.credits set balance = greatest(balance - pay.quantity, 0), updated_at = now()
    where user_id = pay.user_id and kind = pay.product;
  end if;
end $$;

-- True the first time a webhook event id is seen.
create or replace function app.razorpay_first_delivery(p_event_id text, p_event text) returns boolean
language plpgsql volatile security definer set search_path = ''
as $$
begin
  insert into app.razorpay_events (event_id, event) values (p_event_id, p_event);
  return true;
exception when unique_violation then
  return false;
end $$;

do $$
declare f text;
begin
  foreach f in array array[
    'app.razorpay_record_order(uuid, text, integer, integer, text, text, text, boolean)',
    'app.razorpay_mark_paid(text, text, integer)',
    'app.razorpay_apply_subscription(text, text, timestamptz, text, integer, boolean)',
    'app.razorpay_mark_failed(text, text, text)',
    'app.razorpay_mark_refunded(text)',
    'app.razorpay_first_delivery(text, text)'
  ] loop
    execute format('revoke all on function %s from public, anon, authenticated', f);
    if exists (select 1 from pg_roles where rolname = 'service_role') then
      execute format('grant execute on function %s to service_role', f);
    end if;
  end loop;
  if exists (select 1 from pg_roles where rolname = 'service_role') then
    grant usage on schema app to service_role;
    grant execute on function app.apply_store_subscription(uuid, text, text, text, timestamptz, timestamptz, boolean) to service_role;
    grant execute on function app.refresh_paid_plan(uuid), app.expire_lapsed_pro() to service_role;
    -- What the Edge Functions read directly (the service role skips RLS but still needs grants).
    grant select on app.price_list, app.payments, app.razorpay_subscriptions, app.store_subscriptions to service_role;
    grant select (id, plan) on app.profiles to service_role;
  end if;
end $$;

-- Daily at 00:30 IST, when pg_cron is turned on (Database → Extensions → pg_cron).
do $$
begin
  if exists (select 1 from pg_extension where extname = 'pg_cron') then
    perform cron.schedule('stepq-expire-lapsed-pro', '0 19 * * *', 'select app.expire_lapsed_pro()');
  end if;
end $$;

-- ---------------------------------------------------------------------------------------
-- QRuns: Pro members an admin approved; one free a month, then a paid hosting credit each
-- ---------------------------------------------------------------------------------------
create or replace function app.check_qrun_host() returns trigger
language plpgsql security definer set search_path = ''
as $$
declare
  me uuid := auth.uid();
  free_left integer;
  lim integer;
  used integer;
begin
  if me is null or app.i_am_admin() then
    return new;
  end if;
  -- As before: only Pro members (plan_qrun) an admin has made a QRun host.
  if not app.has_feature(me, 'plan_qrun')
     or not exists (select 1 from app.profiles p where p.id = me and p.qrun_host) then
    raise exception 'QRuns are posted by StepQ and by Pro members StepQ has made hosts.'
      using errcode = '42501', hint = 'plan_limit:plan_qrun';
  end if;
  new.official := false;
  -- One at a time, so two quick posts can't both take the last free one.
  perform pg_advisory_xact_lock(hashtext('qrun_hosting:' || me::text));
  lim := app.feature_value(me, 'free_qruns');
  select count(*) into used from app.usage_events
  where user_id = me and kind = 'qrun_hosted' and at >= app.ist_month_start();
  if lim is null or used < lim then
    insert into app.usage_events (user_id, kind) values (me, 'qrun_hosted');
    return new;
  end if;
  update app.credits set balance = balance - 1, updated_at = now()
  where user_id = me and kind = 'qrun_hosting' and balance > 0;
  if found then
    insert into app.usage_events (user_id, kind) values (me, 'qrun_hosted_paid');
    return new;
  end if;
  raise exception '%', case when lim = 0
      then 'Hosting a QRun is ₹99.'
      else format('You''ve hosted your free QRun%s this month. Each one after that is ₹99.', case when lim = 1 then '' else 's' end)
    end
    using errcode = 'P0001', hint = 'plan_limit:qrun_hosting';
end $$;


-- ---------------------------------------------------------------------------------------
-- Streak restores: the month's free ones first, then a paid credit each
-- ---------------------------------------------------------------------------------------
create or replace function app.restore_streak(p_friend uuid, p_today date)
returns integer
language plpgsql volatile security definer set search_path = ''
as $$
declare
  me uuid := auth.uid();
  lim integer;
  used integer;
  need_credit boolean;
begin
  if me is null then
    raise exception 'Sign in first.' using errcode = '42501';
  end if;
  if not exists (select 1 from app.lost_streaks(p_today) l where l.friend_id = p_friend) then
    raise exception 'There''s no streak with them to restore.' using errcode = '22023';
  end if;
  -- One at a time, so two taps can't both squeeze under the limit or spend one credit twice.
  perform pg_advisory_xact_lock(hashtext('streak_restore:' || me::text));
  lim := app.feature_value(me, 'streak_restores');
  select count(*) into used from app.streak_restores
  where user_id = me and created_at >= app.ist_month_start() and not paid;
  need_credit := lim is not null and used >= lim;
  if need_credit and not exists (
    select 1 from app.credits where user_id = me and kind = 'streak_restore' and balance > 0
  ) then
    raise exception '%', case when lim = 0
        then 'Restoring a streak is ₹10.'
        else format('You''ve used your %s free streak restores this month. Each one after that is ₹10.', lim)
      end
      using errcode = 'P0001', hint = 'plan_limit:streak_restores';
  end if;
  insert into app.streak_restores (user_id, friend_id, day, paid) values (me, p_friend, p_today - 1, need_credit)
  on conflict do nothing;
  if found and need_credit then
    update app.credits set balance = balance - 1, updated_at = now()
    where user_id = me and kind = 'streak_restore';
  end if;
  return case when lim is null then null
              when need_credit then 0
              else greatest(lim - used - 1, 0) end;
end $$;

-- My plan: as before, but paid restores don't use up the month's free ones.
create or replace function app.my_plan() returns jsonb
language sql stable security definer set search_path = ''
as $$
  select jsonb_build_object(
    'plan', p.plan,
    'is_pro', p.plan = 'pro',
    'pro_since', p.pro_since,
    'qrun_host', p.qrun_host,
    'qrun_host_requested_at', p.qrun_host_requested_at,
    'theme', p.theme,
    'photo_path', p.photo_path,
    'bff_id', p.bff_id,
    'features', coalesce((
      select jsonb_agg(jsonb_build_object(
        'key', f.key, 'label', f.label, 'kind', f.kind, 'unit', f.unit,
        'free', f.free_value, 'pro', f.pro_value,
        'mine', case when p.plan = 'pro' then f.pro_value else f.free_value end
      ) order by f.sort, f.key)
      from app.plan_features f
    ), '[]'::jsonb),
    'usage', jsonb_build_object(
      'community_posts', (select count(*) from app.usage_events e
                          where e.user_id = p.id and e.kind = 'community_post' and e.at >= app.ist_month_start()),
      'streak_restores', (select count(*) from app.streak_restores r
                          where r.user_id = p.id and r.created_at >= app.ist_month_start() and not r.paid),
      'water_reminders', (select count(*) from app.water_reminders w
                          where w.from_user = p.id
                            and (w.sent_at at time zone 'Asia/Kolkata')::date = app.ist_today())
    ),
    'month_resets_at', (app.ist_month_start() at time zone 'Asia/Kolkata' + interval '1 month') at time zone 'Asia/Kolkata'
  )
  from app.profiles p
  where p.id = auth.uid()
$$;

revoke all on function app.restore_streak(uuid, date) from public, anon;
grant execute on function app.restore_streak(uuid, date) to authenticated;

-- ---------------------------------------------------------------------------------------
-- What the app shows: prices, my credits, my QRun hosting this month, my Pro subscription
-- ---------------------------------------------------------------------------------------
create or replace function app.my_wallet() returns jsonb
language sql stable security definer set search_path = ''
as $$
  select jsonb_build_object(
    'prices', coalesce((
      select jsonb_agg(jsonb_build_object(
        'product', l.product, 'label', l.label, 'amount_paise', l.amount_paise,
        'compare_at_paise', l.compare_at_paise, 'kind', l.kind, 'period_months', l.period_months
      ) order by l.sort) from app.price_list l), '[]'::jsonb),
    'credits', jsonb_build_object(
      'qrun_hosting', coalesce((select balance from app.credits where user_id = auth.uid() and kind = 'qrun_hosting'), 0),
      'streak_restore', coalesce((select balance from app.credits where user_id = auth.uid() and kind = 'streak_restore'), 0)
    ),
    'free_qruns', app.feature_value(auth.uid(), 'free_qruns'),
    'qruns_hosted_free', (
      select count(*) from app.usage_events
      where user_id = auth.uid() and kind = 'qrun_hosted' and at >= app.ist_month_start()
    ),
    -- Pro and approved by an admin: may host QRuns at all.
    'can_host', coalesce((
      select p.qrun_host and app.has_feature(p.id, 'plan_qrun') from app.profiles p where p.id = auth.uid()
    ), false),
    'pro_source', (select pro_source from app.profiles where id = auth.uid()),
    'subscription', (
      select jsonb_build_object(
        'product', s.product, 'status', s.status, 'current_end', s.current_end,
        'cancel_at_period_end', s.cancel_at_period_end
      )
      from app.razorpay_subscriptions s
      where s.user_id = auth.uid() and s.status <> 'created'
      order by s.current_end desc nulls last limit 1
    )
  )
  where auth.uid() is not null
$$;
revoke all on function app.my_wallet() from public, anon;
grant execute on function app.my_wallet() to authenticated;

-- ---------------------------------------------------------------------------------------
-- Admins change one-time prices from the dashboard. Pro prices are set by the Razorpay plans
-- (see supabase/README.md), so they're changed there and in this table together.
-- ---------------------------------------------------------------------------------------
create or replace function app.admin_set_price(p_product text, p_amount_paise integer) returns void
language plpgsql volatile security definer set search_path = ''
as $$
declare
  me uuid := app.admin_check();
  old app.price_list%rowtype;
begin
  select * into old from app.price_list where product = p_product;
  if not found then
    raise exception 'No product called %.', p_product using errcode = '22023';
  end if;
  if old.kind <> 'one_time' then
    raise exception 'Pro prices come from the Razorpay plans. Change the plan in Razorpay first.' using errcode = '22023';
  end if;
  if p_amount_paise is null or p_amount_paise < 100 or p_amount_paise > 10000000 then
    raise exception 'Use a price from ₹1 to ₹1,00,000.' using errcode = '22023';
  end if;
  update app.price_list set amount_paise = p_amount_paise, updated_at = now(), updated_by = me
  where product = p_product;
  insert into app.admin_log (admin_id, action, target, detail)
  values (me, 'set_price', p_product, jsonb_build_object('from', old.amount_paise, 'to', p_amount_paise));
end $$;
revoke all on function app.admin_set_price(text, integer) from public, anon;
grant execute on function app.admin_set_price(text, integer) to authenticated;
