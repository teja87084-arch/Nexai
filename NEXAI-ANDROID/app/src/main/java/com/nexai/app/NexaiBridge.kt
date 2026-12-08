package com.nexai.app

import android.app.Activity
import android.os.Bundle
import com.google.firebase.analytics.FirebaseAnalytics
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.net.HttpURLConnection

class NexaiBridge(
    private val activity: Activity,
    private val webView: WebView
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val engine by lazy {
        AiChat.getInferenceEngine(activity.applicationContext)
    }
    private val analytics by lazy {
        FirebaseAnalytics.getInstance(activity.applicationContext)
    }

    @JavascriptInterface
    fun hasDownloadedModel(): Boolean {
        val modelFile = File(activity.filesDir, "gemma-2b.gguf")
        return modelFile.isFile && modelFile.length() > 0
    }

    @JavascriptInterface
    fun connectSavedModel() {
        scope.launch {
            val modelFile = File(activity.filesDir, "gemma-2b.gguf")
            if (!modelFile.isFile || modelFile.length() == 0L) {
                notifyJs("window.onNativeError && window.onNativeError('Saved Gemma model not found. Download the model again.', 0)")
                return@launch
            }
            notifyJs("window.onModelLoading && window.onModelLoading()")
            loadModel(modelFile.absolutePath)
        }
    }

    @JavascriptInterface
    fun selectModel() {
        scope.launch(Dispatchers.IO) {
            val destination = File(activity.filesDir, "gemma-2b.gguf")
            val temporary = File(activity.filesDir, "gemma-2b.gguf.part")
            var connection: HttpURLConnection? = null

            try {
                notifyJs("window.onModelDownloading && window.onModelDownloading()")

                connection = (URL(
                    "https://huggingface.co/Mwkwk/NEXAI-Default-Model/resolve/main/gemma-2-2b-it-abliterated-Q4_K_M.gguf"
                ).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 30000
                    readTimeout = 60000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "NEXAI-Android")
                }

                connection.connect()

                if (connection.responseCode != 200) {
                    throw Exception("Download failed: HTTP ${connection.responseCode}")
                }

                val total = connection.contentLengthLong
                var downloaded = 0L
                var lastPercent = -1

                connection.inputStream.use { input ->
                    FileOutputStream(temporary).use { output ->
                        val buffer = ByteArray(1024 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count == -1) break
                            output.write(buffer, 0, count)
                            downloaded += count

                            if (total > 0) {
                                val percent = ((downloaded * 100) / total).toInt()
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    notifyJs("window.onModelDownloadProgress && window.onModelDownloadProgress($percent)")
                                }
                            }
                        }
                        output.fd.sync()
                    }
                }

                if (downloaded < 1_500_000_000L) {
                    throw Exception("Downloaded file is incomplete.")
                }

                if (destination.exists()) destination.delete()
                if (!temporary.renameTo(destination)) {
                    throw Exception("Could not save downloaded model.")
                }

                notifyJs("window.onModelSelected && window.onModelSelected()")
                analytics.logEvent("gemma_download_completed", Bundle())

            } catch (e: Exception) {
                temporary.delete()
                val error = e.message ?: "Gemma download failed"
                notifyJs("window.onNativeError && window.onNativeError(${JSONObject.quote(error)}, 0)")
            } finally {
                connection?.disconnect()
            }
        }
    }

    fun loadModel(path: String) {
        scope.launch {
            try {
                val target = withContext(Dispatchers.IO) {
                    File(path).canonicalPath
                }

                withContext(Dispatchers.IO) {
                    engine.state.first {
                        it is InferenceEngine.State.Initialized
                    }
                    engine.loadModel(target)
                    engine.setSystemPrompt(
                        "You are NEXAI, a helpful AI assistant."
                    )
                }

                notifyJs("window.onModelReady && window.onModelReady()")
                analytics.logEvent("gemma_model_loaded", Bundle())

            } catch (e: Exception) {
                android.util.Log.e("NEXAI", "Model loading failed", e)
                val error = "${e.javaClass.simpleName}: ${e.message ?: e.toString()}"
                notifyJs(
                    "window.onNativeError && window.onNativeError(${JSONObject.quote(error)}, 0)"
                )
            }
        }
    }

    @JavascriptInterface
    fun sendPrompt(message: String, predictLength: Int, generationId: Int) {
        analytics.logEvent("chat_message_sent", Bundle())
        scope.launch {
            try {
                engine.sendUserPrompt(message, predictLength).collect { token ->
                    val js = "window.onNativeToken && window.onNativeToken(${JSONObject.quote(token)}, $generationId)"
                    webView.post {
                        webView.evaluateJavascript(js, null)
                    }
                }
                notifyJs(
                    "window.onNativeComplete && window.onNativeComplete($generationId)"
                )
            } catch (e: Exception) {
                notifyJs(
                    "window.onNativeError && window.onNativeError(${JSONObject.quote(e.message ?: "Generation failed")}, $generationId)"
                )
            }
        }
    }

    @JavascriptInterface
    fun stopGeneration() {
        scope.launch(Dispatchers.IO) {
            engine.cancelGeneration()
        }
    }

    private fun notifyJs(script: String) {
        webView.post {
            webView.evaluateJavascript(script, null)
        }
    }

    fun close() {
        scope.cancel()
    }
}
