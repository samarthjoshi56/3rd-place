alter table public.places
  add column if not exists latitude double precision,
  add column if not exists longitude double precision;
alter table public.places
  add constraint places_latitude_range check (latitude is null or latitude between -90 and 90),
  add constraint places_longitude_range check (longitude is null or longitude between -180 and 180);
create index if not exists places_latitude_longitude_idx on public.places(latitude, longitude);
