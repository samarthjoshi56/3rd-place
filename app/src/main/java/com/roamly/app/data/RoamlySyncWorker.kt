package com.roamly.app.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RoamlySyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val store = OfflineStore(applicationContext)
        val client = SupabaseClient(applicationContext)
        if (!client.isConfigured || !client.isSignedIn) return@withContext Result.retry()
        for (item in store.pending()) {
            try {
                client.insert(item.table, item.payload)
                store.markSynced(item.id)
            } catch (_: Exception) {
                store.markFailed(item.id)
                return@withContext Result.retry()
            }
        }
        Result.success()
    }
}
