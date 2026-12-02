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

class NexaiBridge(
    private val activity: Activity,
    private val webView: WebView
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val engine by lazy {
        AiChat.getInferenceEngine(activity.applicationContext)
    }

    @JavascriptInterface
    fun hasDownloadedModel(): Boolean {
        val modelFile = File(activity.filesDir, "model.gguf")
        return modelFile.isFile && modelFile.length() > 0
    }

    @JavascriptInterface
    fun connectSavedModel() {
        scope.launch {
            val modelFile = File(activity.filesDir, "model.gguf")
            if (!modelFile.isFile || modelFile.length() == 0L) {
                notifyJs("window.onNativeError && window.onNativeError('Saved Qwen model not found. Select the model again.', 0)")
                return@launch
            }
            notifyJs("window.onModelLoading && window.onModelLoading()")
            loadModel(modelFile.absolutePath)
        }
    }

    @JavascriptInterface
    fun selectModel() {
        activity.runOnUiThread {
            (activity as? MainActivity)?.openModelPicker()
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
