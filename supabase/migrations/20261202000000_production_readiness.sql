-- Dec 2: production readiness.
--
--   1. Help and feedback inside the app. Members write to StepQ from Profile → Help (and the
--      grievance and privacy links) instead of being sent to an email app. Messages land in
--      app.support_requests, which the stepq.in admin dashboard lists. A member can read and
--      send their own; admins read every row. Ten a day per person, so the form can't be
--      used to flood the inbox.
--   2. Moderating reported posts. Three reports hide a post for everyone but its author until
--      an admin looks at it. Admins now settle it with app.admin_moderate_post: "remove"
--      takes it down for good (kept, hidden, for the records the IT Rules ask for), "keep"
--      clears the reports so far and puts it back. Reports made after a "keep" count again.
--   3. "Download my data" includes the member's help messages.
--   4. Blocking reaches past the community feed. Blocking someone ends any friendship or
--      pending request between the two of you, and from then on neither of you can send the
--      other a friend request, a water reminder or a reply, or find the other in search,
--      suggestions or contacts. Unblocking lifts all of that (the friendship has to be asked
--      for again).
--
-- Additive and safe to re-run. Doesn't change any existing row.

-- ---------------------------------------------------------------- 1. Help and feedback
create table if not exists app.support_requests (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references app.profiles (id) on delete cascade,
  topic text not null check (topic in ('help', 'bug', 'idea', 'privacy', 'grievance', 'account', 'other')),
  message text not null check (char_length(trim(message)) between 10 and 4000),
  -- Where it came from, so a bug can be reproduced. Never anything else about the device.
  platform text check (platform in ('android', 'ios')),
  app_version text check (char_length(app_version) <= 40),
  status text not null default 'open' check (status in ('open', 'answered', 'closed')),
  created_at timestamptz not null default now()
);
create index if not exists support_requests_user_idx on app.support_requests (user_id, created_at desc);
create index if not exists support_requests_open_idx on app.support_requests (created_at) where status = 'open';

alter table app.support_requests enable row level security;
revoke all on app.support_requests from public, anon, authenticated;
grant select on app.support_requests to authenticated;
drop policy if exists support_requests_read on app.support_requests;
create policy support_requests_read on app.support_requests for select to authenticated
  using (user_id = auth.uid());

do $$
begin
  if to_regprocedure('stepq.is_admin()') is not null then
    drop policy if exists admins_read on app.support_requests;
    create policy admins_read on app.support_requests for select to authenticated using (stepq.is_admin());
  end if;
end $$;

-- The only way in. Checks the topic and length, and keeps to ten messages a day per person.
create or replace function app.submit_support_request(
  p_topic text, p_message text, p_platform text default null, p_app_version text default null
) returns uuid
language plpgsql volatile security definer set search_path = ''
as $$
declare
  me uuid := auth.uid();
  m text := trim(coalesce(p_message, ''));
  new_id uuid;
begin
  if me is null then
    raise exception 'Sign in first.' using errcode = '42501';
  end if;
  if not exists (select 1 from app.profiles where id = me) then
    raise exception 'Finish setting up your profile first.' using errcode = '42501';
  end if;
  if char_length(m) < 10 then
    raise exception 'Tell us a little more (at least 10 characters).' using errcode = '22023';
  end if;
  if char_length(m) > 4000 then
    raise exception 'That''s too long. Keep it under 4,000 characters.' using errcode = '22023';
  end if;
  if (select count(*) from app.support_requests
       where user_id = me and created_at > now() - interval '1 day') >= 10 then
    raise exception 'You''ve sent a lot of messages today. We''ll reply to those first.' using errcode = 'P0001';
  end if;
  insert into app.support_requests (user_id, topic, message, platform, app_version)
  values (
    me,
    case when p_topic in ('help', 'bug', 'idea', 'privacy', 'grievance', 'account', 'other') then p_topic else 'other' end,
    m,
    case when p_platform in ('android', 'ios') then p_platform end,
    left(p_app_version, 40)
  )
  returning id into new_id;
  return new_id;
end $$;
revoke all on function app.submit_support_request(text, text, text, text) from public, anon;
grant execute on function app.submit_support_request(text, text, text, text) to authenticated;

-- Admins mark a message answered or closed from the dashboard.
create or replace function app.admin_set_support_status(p_id uuid, p_status text)
returns void
language plpgsql volatile security definer set search_path = ''
as $$
declare me uuid := app.admin_check();
begin
  if p_status not in ('open', 'answered', 'closed') then
    raise exception 'Unknown status.' using errcode = '22023';
  end if;
  update app.support_requests set status = p_status where id = p_id;
  if not found then
    raise exception 'That message no longer exists.' using errcode = 'P0002';
  end if;
  insert into app.admin_log (admin_id, action, target, detail)
  values (me, 'support_status', p_id::text, jsonb_build_object('status', p_status));
end $$;
revoke all on function app.admin_set_support_status(uuid, text) from public, anon;
grant execute on function app.admin_set_support_status(uuid, text) to authenticated;

-- ---------------------------------------------------------------- 2. Reported posts
-- Reports made before this time don't count towards hiding the post (an admin kept it).
alter table app.posts add column if not exists reports_cleared_at timestamptz;

do $$
begin
  alter table app.posts drop constraint if exists posts_status_check;
  alter table app.posts add constraint posts_status_check
    check (status in ('pending', 'approved', 'rejected', 'removed'));
end $$;

-- How many reports still count against a post.
create or replace function app.open_report_count(p_post uuid) returns bigint
language sql stable security definer set search_path = ''
as $$
  select count(*) from app.post_reports x
    join app.posts p on p.id = x.post_id
   where x.post_id = p_post
     and (p.reports_cleared_at is null or x.created_at > p.reports_cleared_at)
$$;
revoke all on function app.open_report_count(uuid) from public, anon, authenticated;

-- Same as 20261127200000_post_cards_blocks_and_approval.sql, counting only open reports, and
-- hiding removed posts from everyone (their authors included).
create or replace function app.post_cards(p_ids uuid[])
returns table (
  id uuid,
  author_id uuid,
  author_name text,
  author_username text,
  author_avatar jsonb,
  parent_id uuid,
  parent_username text,
  body text,
  kind text,
  day date,
  steps integer,
  goal integer,
  created_at timestamptz,
  like_count bigint,
  reply_count bigint,
  repost_count bigint,
  liked boolean,
  reposted boolean
)
language sql stable security definer set search_path = ''
as $f$
  select p.id, p.author, a.display_name, a.username, a.avatar, p.parent_id, pa.username,
         p.body, p.kind, p.day, p.steps, p.goal, p.created_at,
         (select count(*) from app.post_likes l where l.post_id = p.id),
         (select count(*) from app.posts r where r.parent_id = p.id
            and r.status <> 'removed'
            and (r.status = 'approved' or r.author = auth.uid())
            and (r.author = auth.uid() or app.open_report_count(r.id) < 3)
            and not app.is_blocked(auth.uid(), r.author)),
         (select count(*) from app.post_reposts s where s.post_id = p.id),
         exists (select 1 from app.post_likes l where l.post_id = p.id and l.user_id = auth.uid()),
         exists (select 1 from app.post_reposts s where s.post_id = p.id and s.user_id = auth.uid())
  from app.posts p
  join app.profiles a on a.id = p.author
  left join app.posts pp on pp.id = p.parent_id
  left join app.profiles pa on pa.id = pp.author
  where auth.uid() is not null
    and p.id = any (p_ids)
    and p.status <> 'removed'
    and (p.status = 'approved' or p.author = auth.uid())
    and (p.author = auth.uid() or app.open_report_count(p.id) < 3)
    and not app.is_blocked(auth.uid(), p.author)
$f$;
revoke all on function app.post_cards(uuid[]) from public, anon, authenticated;
grant execute on function app.post_cards(uuid[]) to authenticated;

-- "remove": the post is taken down for everyone, its author included, and kept as a record of
-- what was removed. "keep": the reports so far are set aside and it shows again.
create or replace function app.admin_moderate_post(p_post uuid, p_action text)
returns void
language plpgsql volatile security definer set search_path = ''
as $$
declare me uuid := app.admin_check();
begin
  if p_action = 'remove' then
    update app.posts set status = 'removed', reviewed_at = now(), reviewed_by = me where id = p_post;
  elsif p_action = 'keep' then
    update app.posts set reports_cleared_at = now(), reviewed_at = now(), reviewed_by = me,
           status = case when status = 'removed' then 'approved' else status end
     where id = p_post;
  else
    raise exception 'Unknown action.' using errcode = '22023';
  end if;
  if not found then
    raise exception 'That post no longer exists.' using errcode = 'P0002';
  end if;
  insert into app.admin_log (admin_id, action, target, detail)
  values (me, case when p_action = 'remove' then 'remove_post' else 'keep_post' end, p_post::text, '{}'::jsonb);
end $$;
revoke all on function app.admin_moderate_post(uuid, text) from public, anon;
grant execute on function app.admin_moderate_post(uuid, text) to authenticated;

-- ---------------------------------------------------------------- 3. Download my data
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

-- ---------------------------------------------------------------- 4. Blocking, everywhere
-- A new block ends the friendship (or request) between the two people.
create or replace function app.end_friendship_on_block() returns trigger
language plpgsql security definer set search_path = ''
as $$
begin
  delete from app.friendships f
  where (f.requester = new.blocker and f.addressee = new.blocked)
     or (f.requester = new.blocked and f.addressee = new.blocker);
  return new;
end
$$;
revoke all on function app.end_friendship_on_block() from public, anon, authenticated;
drop trigger if exists user_blocks_end_friendship on app.user_blocks;
create trigger user_blocks_end_friendship after insert on app.user_blocks
  for each row execute function app.end_friendship_on_block();

-- No friend requests, water reminders or replies between people when either blocked the other.
create or replace function app.refuse_if_blocked() returns trigger
language plpgsql security definer set search_path = ''
as $$
declare
  a uuid;
  b uuid;
begin
  if tg_table_name = 'friendships' then
    a := new.requester; b := new.addressee;
  elsif tg_table_name = 'water_reminders' then
    a := new.from_user; b := new.to_user;
  elsif tg_table_name = 'posts' then
    if new.parent_id is null then
      return new;
    end if;
    a := new.author;
    select p.author into b from app.posts p where p.id = new.parent_id;
  end if;
  if a is not null and b is not null and app.is_blocked(a, b) then
    raise exception '%', case tg_table_name
        when 'posts' then 'You can''t reply to this post.'
        else 'You can''t do that with this person.'
      end using errcode = '42501';
  end if;
  return new;
end
$$;
revoke all on function app.refuse_if_blocked() from public, anon, authenticated;
drop trigger if exists friendships_refuse_blocked on app.friendships;
create trigger friendships_refuse_blocked before insert on app.friendships
  for each row execute function app.refuse_if_blocked();
drop trigger if exists water_reminders_refuse_blocked on app.water_reminders;
create trigger water_reminders_refuse_blocked before insert on app.water_reminders
  for each row execute function app.refuse_if_blocked();
drop trigger if exists posts_refuse_blocked_reply on app.posts;
create trigger posts_refuse_blocked_reply before insert on app.posts
  for each row execute function app.refuse_if_blocked();

-- Search, suggestions and contacts leave out anyone on either side of a block.
create or replace function app.find_by_username(name text)
returns table (id uuid, display_name text, username text, avatar jsonb)
language sql stable security definer set search_path = ''
as $$
  select p.id, p.display_name, p.username, p.avatar
  from app.profiles p
  where auth.uid() is not null and lower(p.username) = lower(name)
    and not app.is_blocked(auth.uid(), p.id)
$$;

create or replace function app.search_people(q text)
returns table (id uuid, display_name text, username text, avatar jsonb, mutual bigint)
language sql stable security definer set search_path = ''
as $$
  with term as (
    select replace(replace(replace(lower(trim(both from ltrim(trim(q), '@'))), '\', '\\'), '%', '\%'), '_', '\_') as t
  ), mine as (
    select case when f.requester = auth.uid() then f.addressee else f.requester end as friend
    from app.friendships f
    where f.status = 'accepted' and auth.uid() in (f.requester, f.addressee)
  )
  select p.id, p.display_name, p.username, p.avatar,
         (select count(*) from app.friendships f2
           where f2.status = 'accepted'
             and ((f2.requester = p.id and f2.addressee in (select friend from mine))
               or (f2.addressee = p.id and f2.requester in (select friend from mine)))) as mutual
  from app.profiles p, term
  where auth.uid() is not null
    and length(term.t) >= 2
    and p.id <> auth.uid()
    and not app.is_blocked(auth.uid(), p.id)
    and (lower(p.username) like term.t || '%'
         or lower(p.display_name) like term.t || '%'
         or lower(p.display_name) like '% ' || term.t || '%')
  order by (lower(p.username) = replace(term.t, '\', '')) desc,
           (lower(p.username) like term.t || '%') desc,
           mutual desc, p.display_name
  limit 20
$$;

create or replace function app.people_you_may_know()
returns table (id uuid, display_name text, username text, avatar jsonb, mutual bigint)
language sql stable security definer set search_path = ''
as $$
  with mine as (
    select case when f.requester = auth.uid() then f.addressee else f.requester end as friend
    from app.friendships f
    where f.status = 'accepted' and auth.uid() in (f.requester, f.addressee)
  ), theirs as (
    select case when f.requester = m.friend then f.addressee else f.requester end as person
    from mine m
    join app.friendships f on f.status = 'accepted' and m.friend in (f.requester, f.addressee)
  )
  select p.id, p.display_name, p.username, p.avatar, count(*) as mutual
  from theirs t
  join app.profiles p on p.id = t.person
  where auth.uid() is not null
    and t.person <> auth.uid()
    and not app.is_blocked(auth.uid(), t.person)
    and not exists (
      select 1 from app.friendships x
      where (x.requester = auth.uid() and x.addressee = t.person)
         or (x.addressee = auth.uid() and x.requester = t.person)
    )
  group by p.id, p.display_name, p.username, p.avatar
  order by count(*) desc, p.display_name
  limit 20
$$;
revoke all on function app.find_by_username(text), app.search_people(text), app.people_you_may_know() from public, anon;
grant execute on function app.find_by_username(text), app.search_people(text), app.people_you_may_know() to authenticated;
