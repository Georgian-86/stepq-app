-- Scaling row-level security for thousands of members.
--
-- Policies that call auth.uid() directly make Postgres call it again for every row it checks.
-- Wrapped as (select auth.uid()) it is worked out once per query and reused (Supabase's
-- "auth_rls_initplan" advice). Same rules, same answers: only how often the function runs
-- changes. On large tables this turns some reads from seconds into milliseconds, which keeps
-- the Data API's connections free for everyone else.
--
-- This rewrites every policy in the `app` schema in place, so policies added by earlier
-- migrations are covered without copying them here. Safe to re-run: a policy already in the
-- wrapped form is left as it is. No data changes.

do $$
declare
  p record;
  wrapped constant text := '( SELECT auth.uid() AS uid)';
  marker constant text := '<<stepq_uid>>';
  q text;
  c text;
  stmt text;
begin
  for p in
    select schemaname, tablename, policyname, qual, with_check
    from pg_policies
    where schemaname = 'app'
      and (coalesce(qual, '') ~ 'auth\.uid\(\)' or coalesce(with_check, '') ~ 'auth\.uid\(\)')
  loop
    q := p.qual;
    c := p.with_check;
    if q is not null then
      q := replace(replace(replace(q, wrapped, marker), 'auth.uid()', wrapped), marker, wrapped);
    end if;
    if c is not null then
      c := replace(replace(replace(c, wrapped, marker), 'auth.uid()', wrapped), marker, wrapped);
    end if;
    if q is not distinct from p.qual and c is not distinct from p.with_check then
      continue;
    end if;
    stmt := format('alter policy %I on %I.%I', p.policyname, p.schemaname, p.tablename);
    if q is not null then stmt := stmt || format(' using (%s)', q); end if;
    if c is not null then stmt := stmt || format(' with check (%s)', c); end if;
    execute stmt;
  end loop;
end $$;
