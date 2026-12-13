-- Streak snaps (Dec 2026)
--
-- A snap is a photo from the StepQ camera sent to one or more friends from a streak chat, like
-- Snapchat. The app uploads the picture once to the private `snaps` bucket under "<my id>/",
-- then calls app.send_snap() with the friends picked. Each accepted friend gets a row in
-- app.snaps, and today's steps are shared with them too (app.share_steps), so a snap keeps
-- every one of those streaks going.
--
-- Only the sender and the receiver can read a snap or its picture. Rows are written only
-- through app.send_snap() and app.open_snap(); there are no insert or update grants.
--
-- Additive and re-runnable. No existing data is changed (app.export_my_data() gains "snaps").

create table if not exists app.snaps (
  id uuid primary key default gen_random_uuid(),
  from_user uuid not null references app.profiles (id) on delete cascade,
  to_user uuid not null references app.profiles (id) on delete cascade,
  image_path text not null,
  day date not null,
  steps integer not null check (steps between 0 and 200000),
  created_at timestamptz not null default now(),
  opened_at timestamptz,
  check (from_user <> to_user),
  check (split_part(image_path, '/', 1) = from_user::text and char_length(image_path) <= 200)
);
create index if not exists snaps_pair_idx on app.snaps (from_user, to_user, created_at desc);
create index if not exists snaps_to_idx on app.snaps (to_user, created_at desc);
create index if not exists snaps_path_idx on app.snaps (image_path);

alter table app.snaps enable row level security;
drop policy if exists snaps_read on app.snaps;
create policy snaps_read on app.snaps for select to authenticated
  using ((select auth.uid()) in (from_user, to_user));
revoke all on app.snaps from anon, authenticated;
grant select on app.snaps to authenticated;

do $$
begin
  if to_regprocedure('stepq.is_admin()') is not null then
    drop policy if exists admins_read on app.snaps;
    create policy admins_read on app.snaps for select to authenticated using (stepq.is_admin());
  end if;
end $$;

-- Sends a snap to friends and shares today's steps with them. Only accepted friends get it;
-- anyone else in the list is skipped. Returns how many friends got the snap.
create or replace function app.send_snap(p_friends uuid[], p_image text, p_steps integer, p_day date)
returns integer
language plpgsql volatile security definer set search_path = ''
as $$
declare
  me uuid := auth.uid();
  n integer;
begin
  if me is null then
    raise exception 'Sign in first.' using errcode = '42501';
  end if;
  if p_image is null or split_part(p_image, '/', 1) <> me::text or p_image !~ '^[0-9a-f-]{36}/snap-[0-9]+\.jpg$' then
    raise exception 'That photo can''t be sent.' using errcode = '22023';
  end if;
  if p_friends is null or cardinality(p_friends) = 0 then
    raise exception 'Pick at least one friend.' using errcode = '22023';
  end if;
  -- Checks the day and the step count, and keeps each streak going.
  perform app.share_steps(p_friends, p_steps, p_day);
  insert into app.snaps (from_user, to_user, image_path, day, steps)
  select distinct me, f, p_image, p_day, p_steps
  from unnest(p_friends[1:200]) as f
  where app.are_friends(me, f);
  get diagnostics n = row_count;
  return n;
end $$;
revoke all on function app.send_snap(uuid[], text, integer, date) from public, anon;
grant execute on function app.send_snap(uuid[], text, integer, date) to authenticated;

-- Marks a snap sent to me as opened (the sender sees "Opened"). Opening twice keeps the first time.
create or replace function app.open_snap(p_id uuid)
returns void
language sql volatile security definer set search_path = ''
as $$
  update app.snaps set opened_at = now()
  where id = p_id and to_user = auth.uid() and opened_at is null
$$;
revoke all on function app.open_snap(uuid) from public, anon;
grant execute on function app.open_snap(uuid) to authenticated;

-- Whether a picture in the bucket belongs to a snap I sent or got (for the bucket's read policy).
create or replace function app.snap_visible(object_name text)
returns boolean
language sql stable security definer set search_path = ''
as $$
  select auth.uid() is not null and exists (
    select 1 from app.snaps s where s.image_path = object_name and auth.uid() in (s.from_user, s.to_user)
  )
$$;
revoke all on function app.snap_visible(text) from public, anon;
grant execute on function app.snap_visible(text) to authenticated;

-- The bucket: private, JPEG only, up to 3 MB. Only on Supabase (skipped on a plain Postgres
-- without the storage schema).
do $$
begin
  if to_regclass('storage.objects') is null or to_regclass('storage.buckets') is null then
    return;
  end if;
  insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
  values ('snaps', 'snaps', false, 3145728, array['image/jpeg'])
  on conflict (id) do nothing;

  drop policy if exists stepq_snaps_read on storage.objects;
  create policy stepq_snaps_read on storage.objects for select to authenticated
    using (bucket_id = 'snaps' and (split_part(name, '/', 1) = auth.uid()::text or app.snap_visible(name)));
  drop policy if exists stepq_snaps_insert on storage.objects;
  create policy stepq_snaps_insert on storage.objects for insert to authenticated
    with check (bucket_id = 'snaps' and split_part(name, '/', 1) = auth.uid()::text);
  drop policy if exists stepq_snaps_delete on storage.objects;
  create policy stepq_snaps_delete on storage.objects for delete to authenticated
    using (bucket_id = 'snaps' and split_part(name, '/', 1) = auth.uid()::text);
end $$;

-- "Download my data" includes the snaps I sent and got.
create or replace function app.export_my_data()
returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
declare me uuid := auth.uid();
begin
  if me is null then
    raise exception 'Sign in first.' using errcode = '42501';
  end if;
  return jsonb_build_object(
    'exported_at', now(),
    'account', (select jsonb_build_object('id', u.id, 'email', u.email, 'created_at', u.created_at,
                                          'last_sign_in_at', u.last_sign_in_at)
                from auth.users u where u.id = me),
    'profile', (select to_jsonb(p) from app.profiles p where p.id = me),
    'daily_steps', coalesce((select jsonb_agg(to_jsonb(d) order by d.day) from app.daily_steps d where d.user_id = me), '[]'),
    'friendships', coalesce((select jsonb_agg(to_jsonb(f)) from app.friendships f where me in (f.requester, f.addressee)), '[]'),
    'water_reminders', coalesce((select jsonb_agg(to_jsonb(w)) from app.water_reminders w where me in (w.from_user, w.to_user)), '[]'),
    'groups_created', coalesce((select jsonb_agg(to_jsonb(g)) from app.groups g where g.created_by = me), '[]'),
    'group_memberships', coalesce((select jsonb_agg(to_jsonb(m)) from app.group_members m where m.user_id = me), '[]'),
    'qruns_created', coalesce((select jsonb_agg(to_jsonb(q)) from app.qruns q where q.created_by = me), '[]'),
    'qruns_joined', coalesce((select jsonb_agg(to_jsonb(q)) from app.qrun_participants q where q.user_id = me), '[]'),
    'challenge_entries', coalesce((select jsonb_agg(to_jsonb(c)) from app.challenge_entries c where c.user_id = me), '[]'),
    'push_devices', (select count(*) from app.push_tokens t where t.user_id = me),
    'pro_waitlist', (select to_jsonb(w) from app.pro_waitlist w where w.user_id = me),
    'step_shares', coalesce((select jsonb_agg(to_jsonb(s)) from app.step_shares s where me in (s.from_user, s.to_user)), '[]'),
    'snaps', coalesce((select jsonb_agg(to_jsonb(s) order by s.created_at) from app.snaps s where me in (s.from_user, s.to_user)), '[]'),
    'posts', coalesce((select jsonb_agg(to_jsonb(p) order by p.created_at) from app.posts p where p.author = me), '[]'),
    'post_likes', coalesce((select jsonb_agg(to_jsonb(l)) from app.post_likes l where l.user_id = me), '[]'),
    'post_reposts', coalesce((select jsonb_agg(to_jsonb(r)) from app.post_reposts r where r.user_id = me), '[]'),
    'post_reports', coalesce((select jsonb_agg(to_jsonb(r)) from app.post_reports r where r.reporter = me), '[]'),
    'blocks', coalesce((select jsonb_agg(to_jsonb(b)) from app.user_blocks b where b.blocker = me), '[]'),
    'streak_restores', coalesce((select jsonb_agg(to_jsonb(r) order by r.created_at) from app.streak_restores r where r.user_id = me), '[]'),
    'plan_usage', coalesce((select jsonb_agg(to_jsonb(e) order by e.at) from app.usage_events e where e.user_id = me), '[]'),
    'plan', app.my_plan(),
    'plan_changes_by_admins', coalesce((select jsonb_agg(jsonb_build_object('at', l.at, 'action', l.action, 'detail', l.detail) order by l.at)
                                        from app.admin_log l where l.target = me::text), '[]'),
    'profile_photo', (select case when p.photo_path is null then null else
                        jsonb_build_object('path', p.photo_path, 'note', 'The photo file itself is in the app: Profile, then your photo.') end
                      from app.profiles p where p.id = me),
    'contact_lookups', (select count(*) from app.contact_lookups c where c.user_id = me),
    'consents', coalesce((select jsonb_agg(to_jsonb(c) order by c.granted_at) from app.consents c where c.user_id = me), '[]'),
    'parental_consent', case when to_regclass('app.parental_consents') is null then null else
      (select jsonb_build_object('parent_name', c.parent_name, 'parent_email', c.parent_email, 'status', c.status,
                                 'requested_at', c.requested_at, 'responded_at', c.responded_at)
       from app.parental_consents c where c.child_id = me) end,
    'help_messages', coalesce((select jsonb_agg(jsonb_build_object('topic', s.topic, 'message', s.message,
                                 'status', s.status, 'created_at', s.created_at) order by s.created_at)
                               from app.support_requests s where s.user_id = me), '[]')
  );
end
$$;
revoke all on function app.export_my_data() from public, anon;
grant execute on function app.export_my_data() to authenticated;
