package com.khanqah.admin.ui.live

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import okhttp3.*
import okio.ByteString.Companion.toByteString
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val WS_URL = "wss://arrashid.ennbi.com/ws/"
private const val SAMPLE_RATE = 16000

class AudioStreamer {
    private val streaming = AtomicBoolean(false)
    private var audioRecord: AudioRecord? = null
    private var webSocket: WebSocket? = null
    // Each start() is a new connection. Callbacks from an older one (a socket that dies after
    // we already reconnected, or one we closed on purpose) must not be reported as a failure.
    private val connection = AtomicInteger(0)

    private val bufferSize = AudioRecord.getMinBufferSize(
        SAMPLE_RATE,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
    ).coerceAtLeast(4096)

    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        // A connection that goes silent (phone changes network, signal drops) never errors by
        // itself; pings make OkHttp notice within ~30 s so the app can reconnect.
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    fun start(
        sessionId: String = "",
        categoryId: String = "",
        record: Boolean = false,
        onReady: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val url = buildString {
            append(WS_URL)
            val params = mutableListOf<String>()
            if (sessionId.isNotBlank()) params += "session_id=$sessionId"
            if (categoryId.isNotBlank()) params += "category_id=$categoryId"
            if (record) params += "record=true"
            if (params.isNotEmpty()) append("?${params.joinToString("&")}")
        }
        val request = Request.Builder().url(url).build()
        val id = connection.incrementAndGet()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (id != connection.get()) { ws.close(1000, null); return }
                ws.send("""{"format":"pcm","sampleRate":$SAMPLE_RATE}""")
                val ar = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize,
                )
                if (ar.state != AudioRecord.STATE_INITIALIZED) {
                    onError("Microphone unavailable")
                    ws.close(1000, null)
                    return
                }
                audioRecord = ar
                streaming.set(true)
                ar.startRecording()
                onReady()
                Thread {
                    val buf = ByteArray(bufferSize)
                    while (streaming.get()) {
                        val n = ar.read(buf, 0, bufferSize)
                        if (n > 0) ws.send(buf.copyOf(n).toByteString())
                    }
                }.start()
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (id != connection.get()) return
                cleanupAudio()
                onError(describe(t))
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                ws.close(code, null)
                if (id != connection.get()) return
                cleanupAudio()
                // The server ended the stream (relay restarted, or another broadcast holds the slot).
                onError(if (code == 4001) "Another broadcast is already using the stream" else "The stream was closed by the server")
            }
        })
    }

    fun stop() {
        connection.incrementAndGet() // whatever this connection reports from now on is ignored
        streaming.set(false)
        webSocket?.close(1000, null)
        webSocket = null
        cleanupAudio()
    }

    private fun describe(t: Throwable): String =
        if (t is IOException) "Can't reach the server. Check your internet connection."
        else t.message ?: "The stream connection failed"

    private fun cleanupAudio() {
        streaming.set(false)
        audioRecord?.stop()
        audioRecord?.release()
        audioRecord = null
    }
}
