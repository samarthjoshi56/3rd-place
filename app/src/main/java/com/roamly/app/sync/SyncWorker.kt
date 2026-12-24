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
        for (write in store.pending(api.session!!.userId)) {
            try {
                when (write.table) {
                    "reviews" -> api.review(
                        write.payload.getString("place_id"),
                        write.payload.getInt("rating"),
                        write.payload.optString("body"),
                        write.payload.optString("visibility", "private")
                    )
                    else -> api.post(write.table, write.payload, "resolution=merge-duplicates,return=minimal")
                }
                store.markSynced(write.id)
            } catch (_: Exception) {
                store.markFailed(write.id)
                return@withContext Result.retry()
            }
        }
        Result.success()
    }
}
