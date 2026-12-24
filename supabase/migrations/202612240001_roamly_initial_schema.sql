-- Roamly initial schema. Apply with Supabase CLI or SQL editor.
create extension if not exists pgcrypto;
create extension if not exists postgis with schema extensions;
create schema if not exists private;

create type public.profile_visibility as enum ('private','friends','public');
create type public.friendship_status as enum ('pending','accepted','blocked');
create type public.activity_visibility as enum ('private','friends','public');

create table public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  username text unique,
  display_name text not null default '',
  avatar_path text,
  bio text not null default '',
  visibility public.profile_visibility not null default 'private',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint username_format check (username is null or username ~ '^[a-zA-Z0-9_]{3,24}$')
);

create table public.friendships (
  id uuid primary key default gen_random_uuid(),
  requester_id uuid not null references auth.users(id) on delete cascade,
  addressee_id uuid not null references auth.users(id) on delete cascade,
  status public.friendship_status not null default 'pending',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique(requester_id, addressee_id),
  check (requester_id <> addressee_id)
);
create index friendships_addressee_status_idx on public.friendships(addressee_id,status);
create index friendships_requester_status_idx on public.friendships(requester_id,status);

create table public.places (
  id uuid primary key default gen_random_uuid(),
  created_by uuid not null references auth.users(id) on delete cascade,
  name text not null,
  description text not null default '',
  category text not null default 'other',
  address text not null default '',
  location extensions.geography(point,4326),
  source text not null default 'user',
  external_id text,
  visibility public.activity_visibility not null default 'private',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index places_location_gix on public.places using gist(location);
create index places_creator_idx on public.places(created_by);

create table public.visits (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  place_id uuid not null references public.places(id) on delete cascade,
  visited_at timestamptz not null default now(),
  note text not null default '',
  visibility public.activity_visibility not null default 'private',
  created_at timestamptz not null default now(),
  unique(user_id,place_id,visited_at)
);
create index visits_user_time_idx on public.visits(user_id,visited_at desc);

create table public.saved_places (
  user_id uuid not null references auth.users(id) on delete cascade,
  place_id uuid not null references public.places(id) on delete cascade,
  collection_id uuid,
  created_at timestamptz not null default now(),
  primary key(user_id,place_id)
);

create table public.reviews (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  place_id uuid not null references public.places(id) on delete cascade,
  rating smallint not null check(rating between 1 and 5),
  body text not null default '',
  visibility public.activity_visibility not null default 'private',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique(user_id,place_id)
);

create table public.collections (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references auth.users(id) on delete cascade,
  name text not null,
  description text not null default '',
  visibility public.activity_visibility not null default 'private',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
alter table public.saved_places add constraint saved_places_collection_fk
  foreign key(collection_id) references public.collections(id) on delete set null;

create table public.collection_places (
  collection_id uuid not null references public.collections(id) on delete cascade,
  place_id uuid not null references public.places(id) on delete cascade,
  added_at timestamptz not null default now(),
  primary key(collection_id,place_id)
);

create table public.media_links (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references auth.users(id) on delete cascade,
  place_id uuid references public.places(id) on delete cascade,
  visit_id uuid references public.visits(id) on delete cascade,
  provider text not null check(provider in ('instagram','youtube')),
  url text not null,
  created_at timestamptz not null default now(),
  check (
    (provider='instagram' and url ~* '^https?://(www\\.)?instagram\\.com/((p|reel|tv)/[A-Za-z0-9_-]+/?|[A-Za-z0-9_.]+/?)') or
    (provider='youtube' and url ~* '^https?://(www\\.)?(youtube\\.com/(watch\\?v=[A-Za-z0-9_-]+|shorts/[A-Za-z0-9_-]+)|youtu\\.be/[A-Za-z0-9_-]+)')
  ),
  check(place_id is not null or visit_id is not null)
);

create table public.place_photos (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references auth.users(id) on delete cascade,
  place_id uuid not null references public.places(id) on delete cascade,
  storage_path text not null unique,
  caption text not null default '',
  created_at timestamptz not null default now()
);

create table public.activity_events (
  id uuid primary key default gen_random_uuid(),
  actor_id uuid not null references auth.users(id) on delete cascade,
  event_type text not null check(event_type in ('visited','reviewed','saved','created_place','created_collection')),
  place_id uuid references public.places(id) on delete cascade,
  review_id uuid references public.reviews(id) on delete cascade,
  visibility public.activity_visibility not null default 'private',
  created_at timestamptz not null default now()
);
create index activity_events_time_idx on public.activity_events(created_at desc);

create table public.notification_tokens (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  token text not null unique,
  platform text not null default 'android' check(platform in ('android','ios','web')),
  updated_at timestamptz not null default now()
);

create or replace function private.are_friends(a uuid,b uuid)
returns boolean language sql stable security definer
set search_path = pg_catalog as $function$
  select case when a <> auth.uid() and b <> auth.uid() then false else exists (
    select 1 from public.friendships f
    where f.status='accepted'
      and ((f.requester_id=a and f.addressee_id=b) or (f.requester_id=b and f.addressee_id=a))
  ) end;
$function$;
revoke all on function private.are_friends(uuid,uuid) from public;
grant usage on schema private to authenticated;
grant execute on function private.are_friends(uuid,uuid) to authenticated;

create or replace function public.handle_new_user()
returns trigger language plpgsql security definer set search_path = pg_catalog, public as $function$
begin
  insert into public.profiles(id,display_name)
  values(new.id, coalesce(new.raw_user_meta_data->>'display_name',''))
  on conflict(id) do nothing;
  return new;
end;
$function$;
create trigger on_auth_user_created after insert on auth.users
for each row execute procedure public.handle_new_user();

create or replace function public.set_updated_at()
returns trigger language plpgsql set search_path = pg_catalog as $function$
begin new.updated_at=now(); return new; end;
$function$;
do $$ declare t text; begin
  foreach t in array array['profiles','friendships','places','reviews','collections'] loop
    execute format('create trigger set_updated_at before update on public.%I for each row execute procedure public.set_updated_at()',t);
  end loop;
end $$;

alter table public.profiles enable row level security;
alter table public.friendships enable row level security;
alter table public.places enable row level security;
alter table public.visits enable row level security;
alter table public.saved_places enable row level security;
alter table public.reviews enable row level security;
alter table public.collections enable row level security;
alter table public.collection_places enable row level security;
alter table public.media_links enable row level security;
alter table public.place_photos enable row level security;
alter table public.activity_events enable row level security;
alter table public.notification_tokens enable row level security;

create policy "profiles visible by privacy" on public.profiles for select to authenticated
using (id=auth.uid() or visibility='public' or (visibility='friends' and private.are_friends(auth.uid(),id)));
create policy "profile owner insert" on public.profiles for insert to authenticated with check(id=auth.uid());
create policy "profile owner update" on public.profiles for update to authenticated using(id=auth.uid()) with check(id=auth.uid());

create policy "friendship participants read" on public.friendships for select to authenticated
using(requester_id=auth.uid() or addressee_id=auth.uid());
create policy "send friend request" on public.friendships for insert to authenticated
with check(requester_id=auth.uid() and status='pending');
create policy "recipient responds to friend request" on public.friendships for update to authenticated
using(addressee_id=auth.uid() and status='pending')
with check(addressee_id=auth.uid() and status in ('accepted','blocked'));
create policy "friendship participant delete" on public.friendships for delete to authenticated
using(requester_id=auth.uid() or addressee_id=auth.uid());

create policy "places read by visibility" on public.places for select to authenticated
using(created_by=auth.uid() or visibility='public' or (visibility='friends' and private.are_friends(auth.uid(),created_by)));
create policy "place owner insert" on public.places for insert to authenticated with check(created_by=auth.uid());
create policy "place owner update" on public.places for update to authenticated using(created_by=auth.uid()) with check(created_by=auth.uid());
create policy "place owner delete" on public.places for delete to authenticated using(created_by=auth.uid());

create policy "visits read by visibility" on public.visits for select to authenticated
using(user_id=auth.uid() or visibility='public' or (visibility='friends' and private.are_friends(auth.uid(),user_id)));
create policy "visit owner insert" on public.visits for insert to authenticated with check(user_id=auth.uid());
create policy "visit owner update" on public.visits for update to authenticated using(user_id=auth.uid()) with check(user_id=auth.uid());
create policy "visit owner delete" on public.visits for delete to authenticated using(user_id=auth.uid());

create policy "saved places private" on public.saved_places for all to authenticated
using(user_id=auth.uid()) with check(user_id=auth.uid());

create policy "reviews read by visibility" on public.reviews for select to authenticated
using(user_id=auth.uid() or visibility='public' or (visibility='friends' and private.are_friends(auth.uid(),user_id)));
create policy "review owner insert" on public.reviews for insert to authenticated with check(user_id=auth.uid());
create policy "review owner update" on public.reviews for update to authenticated using(user_id=auth.uid()) with check(user_id=auth.uid());
create policy "review owner delete" on public.reviews for delete to authenticated using(user_id=auth.uid());

create policy "collections read by visibility" on public.collections for select to authenticated
using(owner_id=auth.uid() or visibility='public' or (visibility='friends' and private.are_friends(auth.uid(),owner_id)));
create policy "collection owner insert" on public.collections for insert to authenticated with check(owner_id=auth.uid());
create policy "collection owner update" on public.collections for update to authenticated using(owner_id=auth.uid()) with check(owner_id=auth.uid());
create policy "collection owner delete" on public.collections for delete to authenticated using(owner_id=auth.uid());

create policy "collection places visible with collection" on public.collection_places for select to authenticated
using(exists(select 1 from public.collections c where c.id=collection_id));
create policy "collection owner manages places" on public.collection_places for all to authenticated
using(exists(select 1 from public.collections c where c.id=collection_id and c.owner_id=auth.uid()))
with check(exists(select 1 from public.collections c where c.id=collection_id and c.owner_id=auth.uid()));

create policy "media owner or linked place visibility" on public.media_links for select to authenticated
using(owner_id=auth.uid() or exists(select 1 from public.places p where p.id=place_id and (p.visibility='public' or (p.visibility='friends' and private.are_friends(auth.uid(),p.created_by)))));
create policy "media owner insert" on public.media_links for insert to authenticated with check(owner_id=auth.uid());
create policy "media owner update" on public.media_links for update to authenticated using(owner_id=auth.uid()) with check(owner_id=auth.uid());
create policy "media owner delete" on public.media_links for delete to authenticated using(owner_id=auth.uid());

create policy "photos read by place visibility" on public.place_photos for select to authenticated
using(owner_id=auth.uid() or exists(select 1 from public.places p where p.id=place_id and (p.visibility='public' or (p.visibility='friends' and private.are_friends(auth.uid(),p.created_by)))));
create policy "photo owner insert" on public.place_photos for insert to authenticated with check(owner_id=auth.uid() and storage_path like auth.uid()::text || '/%');
create policy "photo owner update" on public.place_photos for update to authenticated using(owner_id=auth.uid()) with check(owner_id=auth.uid());
create policy "photo owner delete" on public.place_photos for delete to authenticated using(owner_id=auth.uid());

create policy "activity read by visibility" on public.activity_events for select to authenticated
using(actor_id=auth.uid() or visibility='public' or (visibility='friends' and private.are_friends(auth.uid(),actor_id)));
create policy "activity owner insert" on public.activity_events for insert to authenticated with check(actor_id=auth.uid());
create policy "activity owner delete" on public.activity_events for delete to authenticated using(actor_id=auth.uid());

create policy "notification tokens owner only" on public.notification_tokens for all to authenticated
using(user_id=auth.uid()) with check(user_id=auth.uid());

insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types)
values('roamly-photos','roamly-photos',false,10485760,array['image/jpeg','image/png','image/webp'])
on conflict(id) do nothing;
create policy "photo storage read by owner or shared place" on storage.objects for select to authenticated
using(bucket_id='roamly-photos' and (owner_id=auth.uid()::text or exists(
  select 1 from public.place_photos ph join public.places p on p.id=ph.place_id
  where ph.storage_path=name and (p.visibility='public' or (p.visibility='friends' and private.are_friends(auth.uid(),p.created_by)))
)));
create policy "photo storage insert own folder" on storage.objects for insert to authenticated
with check(bucket_id='roamly-photos' and (storage.foldername(name))[1]=auth.uid()::text);
create policy "photo storage update own folder" on storage.objects for update to authenticated
using(bucket_id='roamly-photos' and (storage.foldername(name))[1]=auth.uid()::text)
with check(bucket_id='roamly-photos' and (storage.foldername(name))[1]=auth.uid()::text);
create policy "photo storage delete own folder" on storage.objects for delete to authenticated
using(bucket_id='roamly-photos' and (storage.foldername(name))[1]=auth.uid()::text);

-- Realtime is opt-in per table in Supabase. Add core social tables when publication exists.
do $$ begin
  if exists(select 1 from pg_publication where pubname='supabase_realtime') then
    begin alter publication supabase_realtime add table public.friendships; exception when duplicate_object then null; end;
    begin alter publication supabase_realtime add table public.activity_events; exception when duplicate_object then null; end;
    begin alter publication supabase_realtime add table public.reviews; exception when duplicate_object then null; end;
  end if;
end $$;


-- Explicit Data API grants. RLS remains the access-control boundary.
grant usage on schema public to authenticated;
grant select,insert,update,delete on all tables in schema public to authenticated;
grant usage,select on all sequences in schema public to authenticated;
