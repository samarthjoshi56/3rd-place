package com.roamly.app.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.roamly.app.data.OfflineStore
import com.roamly.app.data.RoamlyApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val api = RoamlyApi(applicationContext)
        if (api.session == null) return@withContext Result.success()
        val store = OfflineStore(applicationContext)
        for (write in store.pending()) {
            try {
                api.post(write.table, write.payload)
                store.markSynced(write.id)
            } catch (_: Exception) {
                store.markFailed(write.id)
                return@withContext Result.retry()
            }
        }
        Result.success()
    }
}
