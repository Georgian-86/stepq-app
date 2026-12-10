-- Photo posts (Dec 2026)
--
-- A community post can carry one photo made with the StepQ camera (the step selfie): the app
-- uploads it to the private `post-photos` bucket under "<my id>/", then calls
-- app.create_photo_post(), which makes a normal "today's steps" post and attaches the photo.
-- There is no other way to attach a photo: app.posts has no update grant, and the path must sit
-- in the author's own folder.
--
-- People see a post's photo only when they can see the post (approved or theirs, not removed,
-- not hidden by reports, not blocked): the bucket's read policy asks app.post_photo_visible().
--
-- Additive and re-runnable. No existing data is changed.

alter table app.posts add column if not exists image_path text;
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'posts_image_path_own_folder') then
    alter table app.posts add constraint posts_image_path_own_folder
      check (image_path is null or (split_part(image_path, '/', 1) = author::text and char_length(image_path) <= 200));
  end if;
end $$;

-- Posts a photo from the StepQ camera with today's steps. Same limits as app.create_post().
create or replace function app.create_photo_post(p_body text, p_image text, p_share_day date)
returns uuid
language plpgsql volatile security definer set search_path = ''
as $$
declare
  me uuid := auth.uid();
  new_id uuid;
begin
  if me is null then
    raise exception 'Sign in first.' using errcode = '42501';
  end if;
  if p_image is null or split_part(p_image, '/', 1) <> me::text or p_image !~ '^[0-9a-f-]{36}/post-[0-9]+\.jpg$' then
    raise exception 'That photo can''t be posted.' using errcode = '22023';
  end if;
  if p_share_day is null then
    raise exception 'Photo posts share today''s steps.' using errcode = '22023';
  end if;
  new_id := app.create_post(p_body, null, p_share_day);
  update app.posts set image_path = p_image where id = new_id;
  return new_id;
end $$;
revoke all on function app.create_photo_post(text, text, date) from public, anon;
grant execute on function app.create_photo_post(text, text, date) to authenticated;

-- The photos of the posts I can see, for the feed and threads.
create or replace function app.post_photos(p_ids uuid[])
returns table (id uuid, image_path text)
language sql stable security definer set search_path = ''
as $$
  select c.id, p.image_path
  from app.post_cards(p_ids) c
  join app.posts p on p.id = c.id
  where p.image_path is not null
$$;
revoke all on function app.post_photos(uuid[]) from public, anon;
grant execute on function app.post_photos(uuid[]) to authenticated;

-- Whether I can see the post a photo belongs to (for the bucket's read policy).
create or replace function app.post_photo_visible(object_name text)
returns boolean
language sql stable security definer set search_path = ''
as $$
  select auth.uid() is not null and exists (
    select 1 from app.post_photos(array(select p.id from app.posts p where p.image_path = object_name)) x
  )
$$;
revoke all on function app.post_photo_visible(text) from public, anon;
grant execute on function app.post_photo_visible(text) to authenticated;

-- The bucket: private, JPEG only, up to 3 MB. Only on Supabase (skipped on a plain Postgres
-- without the storage schema).
do $$
begin
  if to_regclass('storage.objects') is null or to_regclass('storage.buckets') is null then
    return;
  end if;
  insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
  values ('post-photos', 'post-photos', false, 3145728, array['image/jpeg'])
  on conflict (id) do nothing;

  drop policy if exists stepq_post_photos_read on storage.objects;
  create policy stepq_post_photos_read on storage.objects for select to authenticated
    using (bucket_id = 'post-photos' and (split_part(name, '/', 1) = auth.uid()::text or app.post_photo_visible(name)));
  drop policy if exists stepq_post_photos_insert on storage.objects;
  create policy stepq_post_photos_insert on storage.objects for insert to authenticated
    with check (bucket_id = 'post-photos' and split_part(name, '/', 1) = auth.uid()::text);
  drop policy if exists stepq_post_photos_delete on storage.objects;
  create policy stepq_post_photos_delete on storage.objects for delete to authenticated
    using (bucket_id = 'post-photos' and split_part(name, '/', 1) = auth.uid()::text);
end $$;
