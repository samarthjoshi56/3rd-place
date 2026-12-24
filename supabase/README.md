# Roamly

Android app for place discovery, a private place journal, and sharing activity with friends.

## Backend
- Supabase project: `roamly`
- Project reference: `dgrvddjhtvsihvwaixfx`
- Region: Mumbai (`ap-south-1`)
- API URL: `https://dgrvddjhtvsihvwaixfx.supabase.co`
- PostgreSQL 17 with PostGIS
- Supabase Auth, PostgREST, Storage and Realtime
- Android uses the publishable key only. Never put a service-role key in the app.

## Applied database migrations
- `202612240001_roamly_initial_schema.sql`
- `202612240002_roamly_security_and_indexes.sql`
- `202612240003_roamly_place_coordinates.sql`

The live database has 12 application tables. RLS is enabled on all 12. The photo bucket is private. Realtime publication includes friendships, activity events and reviews. Security advisor returned no findings after the auth-trigger permissions were restricted.

Run `supabase/tests/security_checks.sql` to verify RLS coverage and the private photo bucket.

## Android features
- Email registration, sign-in, password reset and sign-out.
- Encrypted local session storage with Android Keystore.
- MapLibre map using OpenStreetMap tiles, Photon place search and GPS location.
- Create places, save places, record visits and write ratings/reviews.
- Friend search, requests, accepted friends and activity feed.
- Supabase Realtime subscriptions for social activity.
- Private/friends/public visibility for profiles and content.
- Photo upload to private Supabase Storage with signed photo URLs.
- Instagram and YouTube link validation and sharing.
- Personal collections and add-place-to-collection flow.
- User-scoped SQLite cache and durable offline write queue.
- WorkManager background sync with network constraints.
- Android local notifications for incoming Realtime activity while the app process is active.

## Notifications limitation
Remote push delivery through Firebase Cloud Messaging is not configured. It needs a Firebase project, matching Android app registration and server credentials. The current app uses Supabase Realtime and Android local notifications while the app is running.

## Offline behaviour
Place, save, visit, review, collection and supported link writes are queued locally when the network is unavailable. WorkManager retries them when a network is available. Photo uploads require a network connection.

## Build and tests
GitHub Actions workflow: `.github/workflows/android.yml`
- Runs `testDebugUnitTest`.
- Builds `app-debug.apk`.
- Uploads the APK as `roamly-debug-apk` when the build succeeds.

Unit tests cover allowed and rejected Instagram/YouTube URLs. An Android launch smoke test is in `app/src/androidTest`; it is not part of the current CI job.

## Previous projects
`vehicle-rental-platform` and `widgetlink-bubu-dudu` are paused. Roamly uses its own Supabase project.
