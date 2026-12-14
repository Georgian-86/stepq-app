-- Home banners, edited from the stepq.in admin panel.
--
-- The swipeable banners on the app's Home screen come from app.home_banners. Every signed-in
-- member can read the banners that are switched on; admins (stepq.admins) also see the ones
-- that are off. Nobody writes to the table directly: admins save and delete banners through
-- app.admin_save_banner / app.admin_delete_banner, which refuse anyone who is not an admin and
-- log each change to app.admin_log.
--
-- A banner's link is where a tap goes: a web page (https://...) or a screen in the app
-- (stepq://challenges, stepq://friends, stepq://streaks, stepq://selfie). No link: tapping
-- does nothing.
--
-- Additive and safe to re-run. The five starting banners are added once; re-running it
-- leaves edited or deleted banners as they are.

create table if not exists app.home_banners (
  id uuid primary key default gen_random_uuid(),
  position integer not null default 0,
  label text not null default '',
  title text not null,
  subtitle text not null default '',
  cta text not null default '',
  link text,
  color text not null default 'blue',
  icon text not null default 'walk',
  active boolean not null default true,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  updated_by uuid
);

do $$
begin
  alter table app.home_banners drop constraint if exists home_banners_fields_check;
  alter table app.home_banners add constraint home_banners_fields_check check (
    char_length(label) <= 40
    and char_length(title) between 1 and 40
    and char_length(subtitle) <= 90
    and char_length(cta) <= 16
    and (link is null or (char_length(link) <= 500
         and link ~ '^(https://[^[:space:]]+|stepq://(challenges|friends|streaks|selfie))$'))
    and color in ('blue', 'teal', 'gold', 'red', 'purple', 'green')
    and icon in ('trophy', 'friends', 'camera', 'fire', 'walk', 'run', 'heart', 'gift', 'star', 'water')
  );
end $$;

create index if not exists home_banners_order_idx on app.home_banners (position, created_at);

alter table app.home_banners enable row level security;
alter table app.home_banners force row level security;
revoke all on app.home_banners from anon, authenticated;
grant select on app.home_banners to authenticated;

drop policy if exists home_banners_read on app.home_banners;
create policy home_banners_read on app.home_banners for select to authenticated
  using (active or (select app.i_am_admin()));

-- Add a banner (p_id null) or change one. Returns its id.
create or replace function app.admin_save_banner(
  p_id uuid, p_position integer, p_label text, p_title text, p_subtitle text, p_cta text,
  p_link text, p_color text, p_icon text, p_active boolean
)
returns uuid
language plpgsql volatile security definer set search_path = ''
as $$
declare
  me uuid := app.admin_check();
  bid uuid;
  lnk text := nullif(btrim(coalesce(p_link, '')), '');
begin
  if nullif(btrim(coalesce(p_title, '')), '') is null then
    raise exception 'Give the banner a title.' using errcode = '22023';
  end if;
  if lnk is not null and lnk !~ '^(https://[^[:space:]]+|stepq://(challenges|friends|streaks|selfie))$' then
    raise exception 'The link must start with https:// or be one of the app screens.' using errcode = '22023';
  end if;
  if p_id is null then
    insert into app.home_banners (position, label, title, subtitle, cta, link, color, icon, active, updated_by)
    values (coalesce(p_position, 0), btrim(coalesce(p_label, '')), btrim(p_title), btrim(coalesce(p_subtitle, '')),
            btrim(coalesce(p_cta, '')), lnk, p_color, p_icon, coalesce(p_active, true), me)
    returning id into bid;
  else
    update app.home_banners
       set position = coalesce(p_position, 0), label = btrim(coalesce(p_label, '')), title = btrim(p_title),
           subtitle = btrim(coalesce(p_subtitle, '')), cta = btrim(coalesce(p_cta, '')), link = lnk,
           color = p_color, icon = p_icon, active = coalesce(p_active, true),
           updated_at = now(), updated_by = me
     where id = p_id
    returning id into bid;
    if bid is null then
      raise exception 'That banner no longer exists.' using errcode = 'P0002';
    end if;
  end if;
  insert into app.admin_log (admin_id, action, target, detail)
  values (me, case when p_id is null then 'add_banner' else 'edit_banner' end, bid::text,
          jsonb_build_object('title', btrim(p_title), 'link', lnk, 'active', coalesce(p_active, true)));
  return bid;
end $$;

create or replace function app.admin_delete_banner(p_id uuid)
returns void
language plpgsql volatile security definer set search_path = ''
as $$
declare me uuid := app.admin_check(); t text;
begin
  delete from app.home_banners where id = p_id returning title into t;
  if t is null then
    raise exception 'That banner no longer exists.' using errcode = 'P0002';
  end if;
  insert into app.admin_log (admin_id, action, target, detail)
  values (me, 'delete_banner', p_id::text, jsonb_build_object('title', t));
end $$;

revoke all on function app.admin_save_banner(uuid, integer, text, text, text, text, text, text, text, boolean),
  app.admin_delete_banner(uuid) from public, anon;
grant execute on function app.admin_save_banner(uuid, integer, text, text, text, text, text, text, text, boolean),
  app.admin_delete_banner(uuid) to authenticated;

-- The five banners the app shipped with, added once.
insert into app.home_banners (id, position, label, title, subtitle, cta, link, color, icon) values
  ('b0000000-0000-4000-8000-000000000001', 1, 'StepQ challenges', 'Monthly challenge',
   'Climb the leaderboard with every walk.', 'Join now', 'stepq://challenges', 'blue', 'trophy'),
  ('b0000000-0000-4000-8000-000000000002', 2, 'Better together', 'Walk with friends',
   'Invite friends and start a streak together.', 'Invite', 'stepq://friends', 'teal', 'friends'),
  ('b0000000-0000-4000-8000-000000000003', 3, 'Step selfie', 'Show off your steps',
   'Snap a selfie with your steps on a sticker.', 'Try it', 'stepq://selfie', 'gold', 'camera'),
  ('b0000000-0000-4000-8000-000000000004', 4, 'Streaks', 'Keep streaks alive',
   'Share your steps every day to keep them going.', 'Share', 'stepq://streaks', 'red', 'fire'),
  ('b0000000-0000-4000-8000-000000000005', 5, 'Daily tip', 'Walk 10K today',
   'A 20-minute walk after dinner gets you close.', 'Let''s go', null, 'purple', 'walk')
on conflict (id) do nothing;
