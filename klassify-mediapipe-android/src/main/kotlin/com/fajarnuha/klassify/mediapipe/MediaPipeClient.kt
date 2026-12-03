package com.fajarnuha.klassify.mediapipe

import android.content.Context
import com.fajarnuha.klassify.ClassificationClient
import com.fajarnuha.klassify.ClassificationResult
import com.fajarnuha.klassify.QuestionSet
import com.google.mediapipe.tasks.decision.BooleanQuestion
import com.google.mediapipe.tasks.decision.ChoiceQuestion
import com.google.mediapipe.tasks.decision.DecisionMaker
import com.google.mediapipe.tasks.decision.DecisionMakerDelegate
import com.google.mediapipe.tasks.decision.DecisionMakerOptions
import com.google.mediapipe.tasks.decision.ScoreQuestion
import java.io.Closeable
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Evaluates text and JSON locally using MediaPipe Decision Maker on the CPU.
 *
 * [modelPath] is an Android asset name or the absolute path to a local model file.
 * The model is loaded on the first evaluation and reused until [close].
 */
public class MediaPipeClient public constructor(
    context: Context,
    private val modelPath: String,
    private val maxNumTokens: Int = 512,
) : ClassificationClient, Closeable {
    private val appContext = context.applicationContext
    private val modelFile = File(modelPath)
    override val defaultModel: String = modelFile.name

    private val evaluations = Mutex()
    private val lifecycle = Any()
    private var closed = false
    private var evaluating = false
    private var loaded: LoadedModel? = null

    init {
        require(defaultModel.isNotBlank() && !modelPath.contains("://")) {
            "Use an Android asset name or an absolute local model path"
        }
        require(maxNumTokens > 0) { "maxNumTokens must be positive" }
    }

    /** The per-call [model] must match [defaultModel]. Create a new client to change the model. */
    override suspend fun evaluate(
        state: JsonElement,
        questions: QuestionSet,
        model: String,
    ): ClassificationResult = evaluations.withLock {
        withContext(Dispatchers.IO) {
            synchronized(lifecycle) {
                check(!closed) { "MediaPipeClient is closed" }
                evaluating = true
            }
            try {
                require(model == defaultModel) { "MediaPipeClient is bound to '$defaultModel'" }
                val text = state.toMediaPipeText()
                val schema = questions.json.mapValues { (_, question) -> question.jsonObject.toMediaPipeQuestion() }
                ensureActive()
                val maker = (loaded ?: loadModel().also { loaded = it }).maker
                val answers = buildJsonObject {
                    schema.forEach { (id, question) ->
                        ensureActive()
                        val answer = when (question) {
                            is BooleanQuestion -> maker.evaluate(text, question).toKlassifyAnswer()
                            is ChoiceQuestion -> maker.evaluate(text, question).toKlassifyAnswer(question.criteria.keys)
                            is ScoreQuestion -> maker.evaluate(text, question).toKlassifyAnswer(question.rubric)
                        }
                        put(id, answer)
                    }
                }
                ClassificationResult(buildJsonObject { put("answers", answers) })
            } finally {
                synchronized(lifecycle) {
                    evaluating = false
                    if (closed) detachModel() else null
                }?.close()
            }
        }
    }

    /** Releases the model after any evaluation already in progress and rejects new evaluations. */
    override fun close() {
        synchronized(lifecycle) {
            closed = true
            if (evaluating) null else detachModel()
        }?.close()
    }

    private fun detachModel(): LoadedModel? {
        val previous = loaded
        loaded = null
        return previous
    }

    private fun loadModel(): LoadedModel {
        val staged = if (modelFile.isAbsolute) null else stageAsset()
        try {
            val file = staged ?: modelFile
            require(file.isFile && file.canRead()) { "Cannot read local MediaPipe model '$modelPath'" }
            val options = DecisionMakerOptions.builder()
                .setModelPath(file.absolutePath)
                .setMaxNumTokens(maxNumTokens)
                .setDelegate(DecisionMakerDelegate.CPU)
                .build()
            return LoadedModel(DecisionMaker.createFromOptions(appContext, options), staged)
        } catch (failure: Throwable) {
            staged?.delete()
            throw failure
        }
    }

    private fun stageAsset(): File {
        // A private copy lets MediaPipe mmap the model without overwriting another client's file.
        val staged = File.createTempFile("klassify-model-", ".${modelFile.extension}", appContext.cacheDir)
        try {
            appContext.assets.open(modelPath).use { input ->
                staged.outputStream().use { input.copyTo(it) }
            }
            return staged
        } catch (failure: Throwable) {
            staged.delete()
            throw failure
        }
    }

    private class LoadedModel(val maker: DecisionMaker, private val staged: File?) : Closeable {
        override fun close() {
            try {
                maker.close()
            } finally {
                staged?.delete()
            }
        }
    }
}
