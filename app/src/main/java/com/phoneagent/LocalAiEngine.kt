package com.phoneagent

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import org.nehuatl.llamacpp.LlamaHelper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object LocalAiEngine {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val llmFlow = MutableSharedFlow<LlamaHelper.LLMEvent>(
        extraBufferCapacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private var helper: LlamaHelper? = null
    private var loadedUri: String? = null
    @Volatile
    var isModelLoaded: Boolean = false
        private set

    fun ensureLoaded(context: Context, modelUriString: String, onStatus: (String) -> Unit): Boolean {
        if (isModelLoaded && loadedUri == modelUriString) return true

        onStatus("Loading Qwen 2.5 3B into RAM... (takes ~10–25 sec on first run)")
        val latch = CountDownLatch(1)
        var ok = false

        try {
            helper?.release()
            val h = LlamaHelper(context.contentResolver, scope, llmFlow)
            helper = h

            h.load(path = modelUriString, contextLength = 2048) { id ->
                ok = (id >= 0)
                loadedUri = if (ok) modelUriString else null
                isModelLoaded = ok
                latch.countDown()
            }

            latch.await(90, TimeUnit.SECONDS)
        } catch (e: Exception) {
            onStatus("Model load error: ${e.message}")
            return false
        }

        if (ok) {
            onStatus("Model loaded & ready offline!")
        } else {
            onStatus("Could not load model. Make sure it is a valid .gguf file and you have ~2.5 GB free RAM.")
        }
        return ok
    }

    fun generateReply(
        context: Context,
        prompt: String,
        onStatus: (String) -> Unit = {}
    ): String {
        val savedUri = context.getSharedPreferences("phoneagent", Context.MODE_PRIVATE)
            .getString("model_uri", null)
            ?: return "No AI model selected yet. Tap 'Model' at the top and choose your downloaded .gguf file."

        // Quick check URI is still readable
        runCatching { Uri.parse(savedUri) }.getOrNull()
            ?: return "Saved model URI is invalid. Please tap 'Model' and re-select your .gguf file."

        if (!ensureLoaded(context, savedUri, onStatus)) {
            return "Failed to load the local AI model."
        }

        val h = helper ?: return "AI engine not initialized."
        val formattedPrompt = buildString {
            append("<|im_start|>system\n")
            append("You are PhoneAgent AI, a helpful, concise offline Android assistant. Answer clearly in 2–6 sentences unless asked for more.<|im_end|>\n")
            append("<|im_start|>user\n")
            append(prompt)
            append("<|im_end|>\n")
            append("<|im_start|>assistant\n")
        }

        val output = StringBuilder()
        val doneLatch = CountDownLatch(1)
        var errorMsg: String? = null

        val collectorJob = scope.launch {
            llmFlow.collect { event ->
                when (event) {
                    is LlamaHelper.LLMEvent.Ongoing -> output.append(event.word)
                    is LlamaHelper.LLMEvent.Done -> doneLatch.countDown()
                    is LlamaHelper.LLMEvent.Error -> {
                        errorMsg = event.message
                        doneLatch.countDown()
                    }
                    else -> {}
                }
            }
        }

        try {
            h.predict(formattedPrompt)
            doneLatch.await(120, TimeUnit.SECONDS)
        } catch (e: Exception) {
            errorMsg = e.message
        } finally {
            collectorJob.cancel()
        }

        if (errorMsg != null && output.isEmpty()) {
            return "AI generation error: $errorMsg"
        }

        val result = output.toString()
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
            .trim()

        return result.ifEmpty { "AI returned an empty response. Try asking again!" }
    }
}