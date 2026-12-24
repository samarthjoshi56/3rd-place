package com.roamly.app.sync

import com.roamly.app.data.RoamlyApi
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Supabase Phoenix-channel client for database change events. */
class RealtimeClient(private val api: RoamlyApi, private val onChange: (String) -> Unit) {
    private val client = OkHttpClient.Builder().pingInterval(25, TimeUnit.SECONDS).build()
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var socket: WebSocket? = null
    private var ref = 0
    private val joined = mutableSetOf<String>()

    fun connect() {
        val session = api.session ?: return
        val base = api.realtimeUrl()
        val request = Request.Builder().url("$base/realtime/v1/websocket?apikey=${api.publishableKey()}&vsn=1.0.0").build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                listOf("activity_events", "friendships", "reviews").forEach { table ->
                    val next = (++ref).toString()
                    val payload = JSONObject()
                        .put("config", JSONObject()
                            .put("broadcast", JSONObject().put("ack", false).put("self", false))
                            .put("presence", JSONObject().put("key", ""))
                            .put("postgres_changes", org.json.JSONArray().put(JSONObject().put("event", "*").put("schema", "public").put("table", table))))
                        .put("access_token", session.accessToken)
                    webSocket.send(JSONObject().put("topic", "realtime:public:$table").put("event", "phx_join").put("payload", payload).put("ref", next).toString())
                    joined.add(table)
                }
                scheduler.scheduleAtFixedRate({
                    val heartbeatRef = (++ref).toString()
                    webSocket.send(JSONObject().put("topic", "phoenix").put("event", "heartbeat").put("payload", JSONObject()).put("ref", heartbeatRef).toString())
                }, 25, 25, TimeUnit.SECONDS)
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val msg = JSONObject(text)
                    val event = msg.optString("event")
                    if (event == "postgres_changes" || event == "INSERT" || event == "UPDATE" || event == "DELETE") {
                        val table = msg.optJSONObject("payload")?.optJSONObject("data")?.optString("table").orEmpty()
                        onChange(table.ifBlank { "activity" })
                    }
                } catch (_: Exception) { }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                scheduler.schedule({ if (api.session != null) connect() }, 10, TimeUnit.SECONDS)
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (api.session != null) scheduler.schedule({ connect() }, 5, TimeUnit.SECONDS)
            }
        })
    }
    fun close() { socket?.close(1000, "app stopped"); socket = null; scheduler.shutdownNow(); client.dispatcher.executorService.shutdown() }
}
