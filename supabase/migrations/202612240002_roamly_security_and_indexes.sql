-- Revoke direct API execution of the auth trigger function.
revoke all on function public.handle_new_user() from public;
revoke all on function public.handle_new_user() from anon;
revoke all on function public.handle_new_user() from authenticated;

-- Cover frequently joined foreign-key columns.
create index if not exists activity_events_actor_idx on public.activity_events(actor_id);
create index if not exists activity_events_place_idx on public.activity_events(place_id);
create index if not exists activity_events_review_idx on public.activity_events(review_id);
create index if not exists collection_places_place_idx on public.collection_places(place_id);
create index if not exists collections_owner_idx on public.collections(owner_id);
create index if not exists media_links_owner_idx on public.media_links(owner_id);
create index if not exists media_links_place_idx on public.media_links(place_id);
create index if not exists media_links_visit_idx on public.media_links(visit_id);
create index if not exists notification_tokens_user_idx on public.notification_tokens(user_id);
create index if not exists place_photos_owner_idx on public.place_photos(owner_id);
create index if not exists place_photos_place_idx on public.place_photos(place_id);
create index if not exists reviews_place_idx on public.reviews(place_id);
create index if not exists saved_places_collection_idx on public.saved_places(collection_id);
create index if not exists saved_places_place_idx on public.saved_places(place_id);
create index if not exists visits_place_idx on public.visits(place_id);

-- Revoke direct execution of the trigger function. PostgreSQL still invokes it
-- from the auth.users trigger created by the schema migration.
