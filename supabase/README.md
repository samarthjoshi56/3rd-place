# Roamly

Android place discovery and private place journal.

## Stack
- Kotlin and Jetpack Compose
- Supabase Auth, PostgREST, PostgreSQL, PostGIS, Storage and Realtime schema
- MapLibre Native and OpenStreetMap-compatible tile sources
- SQLite offline cache and durable outbox; WorkManager sync worker
- Android location permissions; FCM delivery requires a Firebase project

## Supabase setup
The connected organization has reached its Free plan limit of two active projects. The Roamly project could not be provisioned. Existing projects were not changed.

1. Create a dedicated Supabase project named `roamly` in Mumbai (`ap-south-1`) or upgrade the organization.
2. Apply `supabase/migrations/202612240001_roamly_initial_schema.sql`.
3. Add the project URL and publishable key to `~/.gradle/gradle.properties`:
   ```properties
   SUPABASE_URL=https://YOUR_PROJECT_REF.supabase.co
   SUPABASE_PUBLISHABLE_KEY=sb_publishable_...
   ```
4. Never put a service-role key in the Android app or repository.
5. Enable Realtime for `friendships`, `activity_events`, and `reviews` in the Supabase dashboard.

## Build
Run `gradle --no-daemon assembleDebug` in Android Studio or a configured Android build environment. GitHub Actions builds a debug APK on each push to `main`.

## Implementation status
The repository contains the initial database schema, RLS policies, private photo bucket, Supabase Auth/REST client, local SQLite cache/outbox and WorkManager sync worker. The Compose screens are still a prototype. Map rendering/search, complete social workflows, photo upload UI, realtime subscriptions, FCM delivery, and end-to-end tests still need implementation and live service credentials. These are not production-ready.
