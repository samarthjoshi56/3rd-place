# Roamly

Android place discovery and private place journal.

## Supabase project
- Project: `roamly`
- Reference: `dgrvddjhtvsihvwaixfx`
- Region: Mumbai (`ap-south-1`)
- API URL: `https://dgrvddjhtvsihvwaixfx.supabase.co`
- Database: PostgreSQL 17
- Client authentication: Supabase Auth
- API access: publishable key only. Never use a service-role key in the Android app.

The Android Gradle configuration now contains the project's URL and publishable key as client configuration. You can override them with `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY` Gradle properties or environment variables.

## Database
Applied migrations:
- `202612240001_roamly_initial_schema.sql`
- `202612240002_roamly_security_and_indexes.sql`

The live database has 12 public application tables. RLS is enabled on all 12. The photo bucket is private. Realtime publication includes `friendships`, `activity_events`, and `reviews`.

Security advisor check returned no security findings after revoking direct API execution of the auth trigger function. Performance advisor still reports RLS init-plan optimization warnings; these are performance items, not security findings.

## Build
GitHub Actions workflow: `.github/workflows/android.yml`
- Runs `testDebugUnitTest` and `assembleDebug` on pushes to `main`.
- Uploads `app-debug.apk` as a workflow artifact when the build succeeds.

## Paused projects
The previous `vehicle-rental-platform` and `widgetlink-bubu-dudu` Supabase projects are paused. Roamly uses its own new project.

## Implementation status
The live backend schema, privacy policies, private photo bucket and Realtime publication are provisioned. Android code includes a Supabase Auth/REST client and a local SQLite cache/outbox with a WorkManager sync worker.

The current Compose screens remain a prototype. Map rendering/search, GPS display, complete authentication UI, friend workflows, activity feed, realtime client subscriptions, photo upload UI, FCM delivery and end-to-end tests are not yet complete. The Android APK build has not yet been verified after the latest changes.
