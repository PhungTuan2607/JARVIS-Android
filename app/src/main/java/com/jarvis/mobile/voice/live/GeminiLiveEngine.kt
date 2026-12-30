package com.jarvis.mobile.voice.live

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import com.jarvis.mobile.BuildConfig
import com.jarvis.mobile.voice.audio.AudioPipeline
import com.jarvis.mobile.voice.persona.PersonaChannel
import com.jarvis.mobile.voice.persona.PersonaContext
import com.jarvis.mobile.voice.persona.PersonaPrompts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Gemini Live API Bidi-Streaming WebSocket Client (Section 3.10 of JARVIS_PROJECT.md).
 * Connects to Gemini Live Bidi-streaming endpoint via OkHttp WebSocket,
 * streams real-time PCM audio chunks, plays back response audio via GeminiLivePlayer,
 * and handles asynchronous tool calls.
 */
class GeminiLiveEngine(
    private val context: Context? = null,
    private val apiKey: String = BuildConfig.GEMINI_API_KEY,
    private val liveModel: String = BuildConfig.GEMINI_LIVE_MODEL,
    private val personaContext: PersonaContext = PersonaContext(channel = PersonaChannel.LIVE)
) {

    companion object {
        private const val TAG = "GeminiLiveEngine"
        private const val WS_URL = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContent"
    }

    interface Listener {
        fun onLiveSessionStarted()
        fun onLiveAudioChunkReceived(audioData: ByteArray)
        fun onLiveTextReceived(text: String)
        fun onLiveToolCallReceived(callId: String, toolName: String, args: JSONObject)
        fun onLiveError(message: String)
        fun onLiveSessionEnded()
    }

    @Volatile
    private var isConnected = false
    @Volatile
    private var isSetupComplete = false
    private var sessionEndedNotified = false

    private var webSocket: WebSocket? = null
    private var streamingJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO)
    private val mainHandler: Handler? by lazy {
        try {
            Handler(Looper.getMainLooper())
        } catch (_: Exception) {
            null
        }
    }
    private var listener: Listener? = null
    private val player = GeminiLivePlayer(sampleRate = 24000)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private fun postToMain(block: () -> Unit) {
        val handler = mainHandler
        if (handler != null) {
            try {
                if (Looper.myLooper() != Looper.getMainLooper()) {
                    handler.post(block)
                    return
                }
            } catch (_: Exception) {
            }
        }
        block()
    }

    private fun notifySessionEnded() {
        if (!sessionEndedNotified) {
            sessionEndedNotified = true
            postToMain {
                listener?.onLiveSessionEnded()
            }
        }
    }

    fun connect(listener: Listener) {
        this.listener = listener
        if (isConnected) return

        if (apiKey.isBlank()) {
            postToMain {
                listener.onLiveError("Gemini API Key không được để trống cho Gemini Live Mode")
            }
            return
        }

        sessionEndedNotified = false
        isSetupComplete = false

        try {
            val request = Request.Builder()
                .url(WS_URL)
                .addHeader("X-Goog-Api-Key", apiKey)
                .build()

            Log.i(TAG, "Connecting to Gemini Live API WebSocket endpoint with model=$liveModel")

            webSocket = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    isConnected = true
                    Log.i(TAG, "Gemini Live WebSocket connection opened successfully. Sending setup payload...")
                    sendInitialSetup(webSocket)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleServerMessage(text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    handleServerMessage(bytes.utf8())
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    isConnected = false
                    isSetupComplete = false
                    val errMsg = t.message?.let { msg ->
                        if (apiKey.isNotBlank()) msg.replace(apiKey, "[REDACTED]") else msg
                    } ?: "Unknown error"
                    Log.e(TAG, "Gemini Live WebSocket connection failed: $errMsg")
                    postToMain {
                        listener.onLiveError("Lỗi kết nối Gemini Live")
                    }
                    notifySessionEnded()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    isConnected = false
                    isSetupComplete = false
                    Log.i(TAG, "Gemini Live WebSocket closed: code=$code")
                    notifySessionEnded()
                }
            })
        } catch (e: Exception) {
            isConnected = false
            isSetupComplete = false
            Log.e(TAG, "Failed to initialize Gemini Live connection (details redacted for security)")
            postToMain {
                listener.onLiveError("Không thể khởi tạo kết nối Gemini Live")
            }
            notifySessionEnded()
        }
    }

    private fun sendInitialSetup(ws: WebSocket) {
        try {
            val setupObj = JSONObject().apply {
                put("model", liveModel)
                put("generationConfig", JSONObject().apply {
                    put("responseModalities", JSONArray().put("AUDIO"))
                    put("speechConfig", JSONObject().apply {
                        put("voiceConfig", JSONObject().apply {
                            put("prebuiltVoiceConfig", JSONObject().apply {
                                put("voiceName", "Puck")
                            })
                        })
                    })
                })
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", PersonaPrompts.buildCompactSystemPrompt(personaContext))))
                })
                put("tools", JSONArray().put(JSONObject().apply {
                    put("functionDeclarations", JSONArray().apply {
                        put(JSONObject().apply {
                            put("name", "ask_brain")
                            put("description", "Thực thi công cụ hệ thống hoặc tác vụ bộ não")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject().apply {
                                    put("task", JSONObject().apply {
                                        put("type", "STRING")
                                        put("description", "Nội dung câu hỏi hoặc tác vụ cần thực hiện")
                                    })
                                })
                                put("required", JSONArray().put("task"))
                            })
                        })
                        put(JSONObject().apply {
                            put("name", "end_conversation")
                            put("description", "Kết thúc phiên trò chuyện giọng nói hiện tại và chuyển về chế độ chờ (Standby) khi người dùng cho phép nghỉ hoặc chào tạm biệt.")
                            put("parameters", JSONObject().apply {
                                put("type", "OBJECT")
                                put("properties", JSONObject())
                            })
                        })
                    })
                }))
            }

            val payload = JSONObject().put("setup", setupObj)
            ws.send(payload.toString())
            Log.i(TAG, "Sent initial setup payload to Gemini Live")
        } catch (e: Exception) {
            Log.e(TAG, "Error sending initial setup payload: ${e.message}", e)
        }
    }

    fun startPcmStreaming(audioPipeline: AudioPipeline) {
        if (!isConnected) return

        streamingJob = scope.launch {
            audioPipeline.pcmFlow.collect { chunk ->
                if (isConnected && isSetupComplete) {
                    sendAudioChunk(chunk.data)
                }
            }
        }
    }

    fun sendAudioChunk(pcmData: ByteArray) {
        if (!isConnected || !isSetupComplete || webSocket == null || pcmData.isEmpty()) return

        try {
            val base64Data = Base64.encodeToString(pcmData, Base64.NO_WRAP)
            val chunkObj = JSONObject().apply {
                put("realtimeInput", JSONObject().apply {
                    put("mediaChunks", JSONArray().put(JSONObject().apply {
                        put("mimeType", "audio/pcm;rate=16000")
                        put("data", base64Data)
                    }))
                })
            }
            webSocket?.send(chunkObj.toString())
        } catch (e: Exception) {
            Log.w(TAG, "Error sending audio chunk: ${e.message}")
        }
    }

    fun sendToolResponse(callId: String, resultJson: JSONObject) {
        if (!isConnected || webSocket == null) return

        try {
            val responseObj = JSONObject().apply {
                put("toolResponse", JSONObject().apply {
                    put("functionResponses", JSONArray().put(JSONObject().apply {
                        put("response", JSONObject().put("output", resultJson))
                        put("id", callId)
                    }))
                })
            }
            webSocket?.send(responseObj.toString())
            Log.i(TAG, "Sent tool response for callId=$callId")
        } catch (e: Exception) {
            Log.e(TAG, "Error sending Live tool response (details redacted)", e)
        }
    }

    private fun handleServerMessage(text: String) {
        try {
            val json = JSONObject(text)

            if (json.has("setupComplete")) {
                isSetupComplete = true
                Log.i(TAG, "Gemini Live setupComplete received from server")
                postToMain {
                    listener?.onLiveSessionStarted()
                }
                return
            }

            if (json.has("serverContent")) {
                val serverContent = json.getJSONObject("serverContent")

                if (serverContent.has("interrupted") && serverContent.getBoolean("interrupted")) {
                    player.clearQueue()
                }

                if (serverContent.has("modelTurn")) {
                    val parts = serverContent.getJSONObject("modelTurn").optJSONArray("parts") ?: JSONArray()
                    for (i in 0 until parts.length()) {
                        val part = parts.getJSONObject(i)

                        if (part.has("inlineData")) {
                            val inlineData = part.getJSONObject("inlineData")
                            val base64Audio = inlineData.optString("data")
                            if (base64Audio.isNotBlank()) {
                                val audioBytes = Base64.decode(base64Audio, Base64.NO_WRAP)
                                player.playChunk(audioBytes)
                                postToMain {
                                    listener?.onLiveAudioChunkReceived(audioBytes)
                                }
                            }
                        }

                        if (part.has("text")) {
                            val responseText = part.getString("text")
                            postToMain {
                                listener?.onLiveTextReceived(responseText)
                            }
                        }
                    }
                }
            }

            if (json.has("toolCall")) {
                val toolCall = json.getJSONObject("toolCall")
                val functionCalls = toolCall.optJSONArray("functionCalls") ?: JSONArray()
                for (i in 0 until functionCalls.length()) {
                    val fc = functionCalls.getJSONObject(i)
                    val callId = fc.optString("id", "call_$i")
                    val name = fc.optString("name")
                    val args = fc.optJSONObject("args") ?: JSONObject()

                    Log.i(TAG, "Received Live tool call: id=$callId, name=$name (arguments redacted)")
                    postToMain {
                        listener?.onLiveToolCallReceived(callId, name, args)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing Live WebSocket message: ${e.message}", e)
        }
    }

    fun disconnect() {
        isConnected = false
        isSetupComplete = false
        streamingJob?.cancel()
        streamingJob = null
        player.stop()
        webSocket?.close(1000, "User disconnected")
        webSocket = null
        notifySessionEnded()
        listener = null
        Log.i(TAG, "Gemini Live session disconnected")
    }

    fun isConnected(): Boolean = isConnected
}
