-- Google Play Billing: what Android members buy inside the app.
--
-- Google Play's payments policy says digital goods sold in an app on Play go through Google Play
-- Billing, so the Android app sells Pro (monthly, yearly), an extra QRun hosting and an extra
-- streak restore through Play. The website keeps Razorpay and iOS keeps the App Store.
--
-- Nothing is granted on the phone. The app hands the purchase token to the play-verify Edge
-- Function, which asks Google's Play Developer API about it, then calls the functions below with
-- the service role. Play's real-time developer notifications (play-notifications) keep Pro in step
-- with renewals, cancellations, refunds and expiry when the app isn't open.
--
-- Play product ids are the same as app.price_list.product: pro_monthly, pro_yearly (subscriptions)
-- and qrun_hosting, streak_restore (consumable one-time products).
--
-- Additive and safe to re-run: new tables, a wider pro_source check, and new versions of
-- app.refresh_paid_plan(), app.expire_lapsed_pro() and app.my_wallet(). No existing row changes.

-- ---------------------------------------------------------------------------------------
-- Where Pro came from
-- ---------------------------------------------------------------------------------------
alter table app.profiles drop constraint if exists profiles_pro_source_check;
alter table app.profiles add constraint profiles_pro_source_check
  check (pro_source in ('admin', 'app_store', 'razorpay', 'google_play'));

-- ---------------------------------------------------------------------------------------
-- Pro bought on Google Play. One row per purchase token (Play keeps the token for the life of
-- the subscription; an upgrade or a re-subscribe after it ended gets a new one).
-- ---------------------------------------------------------------------------------------
create table if not exists app.play_subscriptions (
  purchase_token text primary key check (char_length(purchase_token) <= 1000),
  user_id uuid references app.profiles (id) on delete set null,
  product text not null check (product in ('pro_monthly', 'pro_yearly')),
  -- Play's latest order id (GPA.1234-…, with ..0, ..1 for each renewal).
  latest_order_id text,
  -- Play's subscriptionState: SUBSCRIPTION_STATE_ACTIVE, _IN_GRACE_PERIOD, _ON_HOLD, _PAUSED,
  -- _CANCELED (stopped renewing, still paid up to expires_at), _EXPIRED, _PENDING, …
  state text not null,
  expires_at timestamptz,
  auto_renew boolean,
  -- Refunded or revoked by Google: Pro ends straight away.
  revoked_at timestamptz,
  -- License testers' purchases (test cards) never count as revenue.
  test boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists play_subscriptions_user_idx on app.play_subscriptions (user_id);
alter table app.play_subscriptions enable row level security;
alter table app.play_subscriptions force row level security;
revoke all on app.play_subscriptions from public, anon, authenticated;
grant select on app.play_subscriptions to authenticated;
drop policy if exists play_subscriptions_read on app.play_subscriptions;
create policy play_subscriptions_read on app.play_subscriptions for select to authenticated
  using (user_id = auth.uid());

-- One-time purchases (QRun hosting, streak restore). The token is the key, so one purchase
-- can only ever be granted once.
create table if not exists app.play_purchases (
  purchase_token text primary key check (char_length(purchase_token) <= 1000),
  -- Kept when the account is deleted: payment records are needed for accounts and tax.
  user_id uuid references app.profiles (id) on delete set null,
  product text not null check (product in ('qrun_hosting', 'streak_restore')),
  order_id text,
  quantity integer not null default 1 check (quantity between 1 and 10),
  -- What we charge for it in app.price_list at the time, for the dashboard (Play has the real figure).
  amount_paise integer,
  status text not null default 'granted' check (status in ('granted', 'refunded')),
  test boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists play_purchases_user_idx on app.play_purchases (user_id, created_at desc);
create index if not exists play_purchases_created_idx on app.play_purchases (created_at desc);
alter table app.play_purchases enable row level security;
alter table app.play_purchases force row level security;
revoke all on app.play_purchases from public, anon, authenticated;
grant select on app.play_purchases to authenticated;
drop policy if exists play_purchases_read on app.play_purchases;
create policy play_purchases_read on app.play_purchases for select to authenticated
  using (user_id = auth.uid());

do $$
begin
  if to_regprocedure('stepq.is_admin()') is not null then
    drop policy if exists admins_read on app.play_subscriptions;
    create policy admins_read on app.play_subscriptions for select to authenticated using (stepq.is_admin());
    drop policy if exists admins_read on app.play_purchases;
    create policy admins_read on app.play_purchases for select to authenticated using (stepq.is_admin());
  end if;
end $$;

-- ---------------------------------------------------------------------------------------
-- Paid Pro, now from three stores
-- ---------------------------------------------------------------------------------------
-- Same as before, plus Google Play. Pro an admin gave is never taken away here.
create or replace function app.refresh_paid_plan(p_user uuid) returns text
language plpgsql volatile security definer set search_path = ''
as $$
declare
  p app.profiles%rowtype;
  store_active boolean;
  rzp_active boolean;
  play_active boolean;
  source text;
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
           or (status = 'cancelled' and cancel_at_period_end))
  ) into rzp_active;
  -- Paid up and not refunded. A grace period still counts (Google is retrying the card);
  -- on hold, paused and pending don't.
  select exists (
    select 1 from app.play_subscriptions
    where user_id = p_user and revoked_at is null and expires_at > now()
      and state in ('SUBSCRIPTION_STATE_ACTIVE', 'SUBSCRIPTION_STATE_IN_GRACE_PERIOD', 'SUBSCRIPTION_STATE_CANCELED')
  ) into play_active;

  source := case when rzp_active then 'razorpay'
                 when play_active then 'google_play'
                 when store_active then 'app_store' end;

  perform set_config('stepq.store_sync', 'on', true);
  if source is not null and p.plan <> 'pro' then
    update app.profiles set plan = 'pro', pro_since = coalesce(pro_since, now()), pro_source = source
    where id = p_user;
  elsif p.plan = 'pro' and p.pro_source in ('app_store', 'razorpay', 'google_play') then
    if source is not null then
      update app.profiles set pro_source = source where id = p_user;
    else
      update app.profiles set plan = 'free', pro_since = null, pro_source = null where id = p_user;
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

create or replace function app.expire_lapsed_pro() returns integer
language plpgsql volatile security definer set search_path = ''
as $$
declare
  u uuid;
  n integer := 0;
begin
  for u in
    select id from app.profiles where plan = 'pro' and pro_source in ('app_store', 'razorpay', 'google_play')
  loop
    if app.refresh_paid_plan(u) = 'free' then
      n := n + 1;
    end if;
  end loop;
  return n;
end $$;
revoke all on function app.expire_lapsed_pro() from public, anon, authenticated;

-- ---------------------------------------------------------------------------------------
-- Called only by the play-verify and play-notifications Edge Functions, with the service role
-- ---------------------------------------------------------------------------------------
-- Records what Google says about a Pro subscription and updates the member's plan. p_user may be
-- null for a notification about a token we already know. A token already linked to another
-- StepQ account is refused, so one Google account can't hand Pro to two StepQ accounts.
create or replace function app.play_apply_subscription(
  p_user uuid,
  p_token text,
  p_product text,
  p_order_id text,
  p_state text,
  p_expires_at timestamptz,
  p_auto_renew boolean,
  p_test boolean,
  p_revoked boolean default false
) returns text
language plpgsql volatile security definer set search_path = ''
as $$
declare
  owner_id uuid;
  member uuid;
begin
  select user_id into owner_id from app.play_subscriptions where purchase_token = p_token;
  if p_user is not null and owner_id is not null and owner_id <> p_user then
    raise exception 'This Google Play subscription belongs to another StepQ account.' using errcode = '42501';
  end if;
  member := coalesce(owner_id, p_user);
  if member is not null and not exists (select 1 from app.profiles where id = member) then
    raise exception 'Finish setting up your profile first.' using errcode = 'P0002';
  end if;

  insert into app.play_subscriptions as s
    (purchase_token, user_id, product, latest_order_id, state, expires_at, auto_renew, revoked_at, test)
  values (p_token, member, p_product, p_order_id, p_state, p_expires_at, p_auto_renew,
          case when p_revoked then now() end, coalesce(p_test, false))
  on conflict (purchase_token) do update
    set user_id = coalesce(s.user_id, excluded.user_id),
        product = excluded.product,
        latest_order_id = coalesce(excluded.latest_order_id, s.latest_order_id),
        state = excluded.state,
        -- Google's answer is the truth at the time it was read; a refund ends it outright.
        expires_at = excluded.expires_at,
        auto_renew = coalesce(excluded.auto_renew, s.auto_renew),
        revoked_at = coalesce(s.revoked_at, excluded.revoked_at),
        test = excluded.test,
        updated_at = now();

  if member is null then
    return null;
  end if;
  return app.refresh_paid_plan(member);
end $$;
revoke all on function app.play_apply_subscription(uuid, text, text, text, text, timestamptz, boolean, boolean, boolean)
  from public, anon, authenticated;

-- Grants a one-time purchase once: adds its credits and records it. Calling it again with the
-- same token (the app retrying, a notification) changes nothing. Returns the member's credits.
create or replace function app.play_grant_purchase(
  p_user uuid,
  p_token text,
  p_product text,
  p_order_id text,
  p_quantity integer,
  p_test boolean
) returns jsonb
language plpgsql volatile security definer set search_path = ''
as $$
declare
  existing app.play_purchases%rowtype;
begin
  if p_product not in ('qrun_hosting', 'streak_restore') then
    raise exception 'Unknown product %.', p_product using errcode = '22023';
  end if;
  if not exists (select 1 from app.profiles where id = p_user) then
    raise exception 'Finish setting up your profile first.' using errcode = 'P0002';
  end if;
  select * into existing from app.play_purchases where purchase_token = p_token for update;
  if found then
    if existing.user_id is distinct from p_user then
      raise exception 'This purchase belongs to another StepQ account.' using errcode = '42501';
    end if;
  else
    insert into app.play_purchases (purchase_token, user_id, product, order_id, quantity, amount_paise, test)
    values (p_token, p_user, p_product, p_order_id, greatest(1, least(coalesce(p_quantity, 1), 10)),
            (select amount_paise from app.price_list where product = p_product), coalesce(p_test, false));
    insert into app.credits as c (user_id, kind, balance)
    values (p_user, p_product, greatest(1, least(coalesce(p_quantity, 1), 10)))
    on conflict (user_id, kind) do update set balance = c.balance + excluded.balance, updated_at = now();
  end if;
  return (select coalesce(jsonb_object_agg(kind, balance), '{}'::jsonb) from app.credits where user_id = p_user);
end $$;
revoke all on function app.play_grant_purchase(uuid, text, text, text, integer, boolean) from public, anon, authenticated;

-- Google refunded or charged back a one-time purchase: take back what's left of its credits.
-- Credits already used stay used.
create or replace function app.play_mark_purchase_refunded(p_token text) returns void
language plpgsql volatile security definer set search_path = ''
as $$
declare
  pur app.play_purchases%rowtype;
begin
  select * into pur from app.play_purchases where purchase_token = p_token for update;
  if not found or pur.status = 'refunded' then
    return;
  end if;
  update app.play_purchases set status = 'refunded', updated_at = now() where purchase_token = p_token;
  if pur.user_id is not null then
    update app.credits set balance = greatest(0, balance - pur.quantity), updated_at = now()
    where user_id = pur.user_id and kind = pur.product;
  end if;
end $$;
revoke all on function app.play_mark_purchase_refunded(text) from public, anon, authenticated;

-- Google refunded or charged back a Pro subscription: Pro from it ends now.
create or replace function app.play_revoke_subscription(p_token text) returns text
language plpgsql volatile security definer set search_path = ''
as $$
declare
  member uuid;
begin
  update app.play_subscriptions set revoked_at = coalesce(revoked_at, now()), updated_at = now()
  where purchase_token = p_token
  returning user_id into member;
  if member is null then
    return null;
  end if;
  return app.refresh_paid_plan(member);
end $$;
revoke all on function app.play_revoke_subscription(text) from public, anon, authenticated;

-- ---------------------------------------------------------------------------------------
-- The wallet, now with a Google Play subscription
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
    ),
    -- Pro bought on Google Play: managed in the Play Store, so the app only shows it.
    'play_subscription', (
      select jsonb_build_object(
        'product', s.product, 'state', s.state, 'expires_at', s.expires_at, 'auto_renew', s.auto_renew
      )
      from app.play_subscriptions s
      where s.user_id = auth.uid() and s.revoked_at is null
      order by s.expires_at desc nulls last limit 1
    )
  )
  where auth.uid() is not null
$$;
revoke all on function app.my_wallet() from public, anon;
grant execute on function app.my_wallet() to authenticated;

-- The Edge Functions run as the service role: let them call these and read the Play tables.
do $$
begin
  if exists (select 1 from pg_roles where rolname = 'service_role') then
    grant usage on schema app to service_role;
    grant execute on function
      app.play_apply_subscription(uuid, text, text, text, text, timestamptz, boolean, boolean, boolean),
      app.play_grant_purchase(uuid, text, text, text, integer, boolean),
      app.play_mark_purchase_refunded(text),
      app.play_revoke_subscription(text),
      app.refresh_paid_plan(uuid),
      app.expire_lapsed_pro()
    to service_role;
    grant select on app.play_subscriptions, app.play_purchases to service_role;
  end if;
end $$;
