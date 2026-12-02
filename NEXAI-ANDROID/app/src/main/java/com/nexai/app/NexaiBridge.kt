package com.nexai.app

import android.app.Activity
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
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class NexaiBridge(
    private val activity: Activity,
    private val webView: WebView
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val engine by lazy {
        AiChat.getInferenceEngine(activity.applicationContext)
    }

    private val modelUrl =
        "https://huggingface.co/Mwkwk/NEXAI-Default-Model/resolve/main/gemma-2-2b-it-abliterated-Q4_K_M.gguf"

    private val expectedHash =
        "5f0264dd8197b8f96b6f363461cc9d5b7ad49284d2849c68942f43109a1252c4"

    @JavascriptInterface
    fun hasDownloadedModel(): Boolean {
        val modelFile = File(activity.filesDir, "model.gguf")
        return modelFile.isFile && modelFile.length() > 0
    }

    @JavascriptInterface
    fun selectModel() {
        activity.runOnUiThread {
            (activity as? MainActivity)?.openModelPicker()
        }
    }

    @JavascriptInterface
    fun downloadModel() {
        scope.launch {
            try {
                notifyJs("window.onModelDownloading && window.onModelDownloading()")

                val modelFile = withContext(Dispatchers.IO) {
                    downloadAndVerify()
                }

                notifyJs("window.onModelLoading && window.onModelLoading()")
                loadModel(modelFile.absolutePath)

            } catch (e: Exception) {
                android.util.Log.e("NEXAI", "Model download failed", e)
                val error = "${e.javaClass.simpleName}: ${e.message ?: "Download failed"}"
                notifyJs(
                    "window.onNativeError && window.onNativeError(${JSONObject.quote(error)}, 0)"
                )
            }
        }
    }

    private fun downloadAndVerify(): File {
        val destination = File(activity.filesDir, "model.gguf")
        val partial = File(activity.filesDir, "model.gguf.part")

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count == -1) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        if (destination.exists()) {
            if (sha256(destination) == expectedHash) return destination
            destination.delete()
        }

        val existing = if (partial.exists()) partial.length() else 0L
        val connection = (URL(modelUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30000
            readTimeout = 60000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NEXAI-Android")
            if (existing > 0) {
                setRequestProperty("Range", "bytes=$existing-")
            }
        }

        try {
            val response = connection.responseCode

            if (response != HttpURLConnection.HTTP_OK &&
                response != HttpURLConnection.HTTP_PARTIAL
            ) {
                throw Exception("Download server returned HTTP $response")
            }

            val append = response == HttpURLConnection.HTTP_PARTIAL
            val startingBytes = if (append) existing else 0L
            val totalBytes = startingBytes + connection.contentLengthLong

            connection.inputStream.buffered().use { input ->
                FileOutputStream(partial, append).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    var downloaded = startingBytes
                    var lastPercent = -1

                    while (true) {
                        val count = input.read(buffer)
                        if (count == -1) break

                        output.write(buffer, 0, count)
                        downloaded += count

                        if (totalBytes > 0) {
                            val percent = ((downloaded * 100) / totalBytes)
                                .toInt().coerceIn(0, 100)

                            if (percent != lastPercent) {
                                lastPercent = percent
                                notifyJs(
                                    "window.onModelDownloadProgress && window.onModelDownloadProgress($percent)"
                                )
                            }
                        }
                    }

                    output.flush()
                    output.fd.sync()
                }
            }
        } finally {
            connection.disconnect()
        }

        val actualHash = sha256(partial)
        if (actualHash != expectedHash) {
            partial.delete()
            throw Exception("SHA-256 verification failed. Please download again.")
        }

        if (!partial.renameTo(destination)) {
            throw Exception("Could not save downloaded model")
        }

        return destination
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
