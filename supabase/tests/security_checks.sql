-- Run after applying migrations. Fails if any user-data table has RLS disabled.
do $$
declare t text;
begin
  foreach t in array array[
    'profiles','friendships','places','visits','saved_places','reviews',
    'collections','collection_places','media_links','place_photos',
    'activity_events','notification_tokens'
  ] loop
    if not exists (
      select 1 from pg_class c join pg_namespace n on n.oid=c.relnamespace
      where n.nspname='public' and c.relname=t and c.relrowsecurity
    ) then
      raise exception 'RLS is not enabled for public.%', t;
    end if;
    if not exists (
      select 1 from pg_policies p
      where p.schemaname='public' and p.tablename=t
    ) then
      raise exception 'No RLS policies exist for public.%', t;
    end if;
  end loop;
end $$;

-- Confirm the photo bucket is private.
do $$
begin
  if not exists(select 1 from storage.buckets where id='roamly-photos' and public=false) then
    raise exception 'roamly-photos bucket is missing or public';
  end if;
end $$;

select tablename, rowsecurity
from pg_tables
where schemaname='public'
  and tablename in ('profiles','friendships','places','visits','saved_places','reviews',
    'collections','collection_places','media_links','place_photos','activity_events','notification_tokens')
order by tablename;
