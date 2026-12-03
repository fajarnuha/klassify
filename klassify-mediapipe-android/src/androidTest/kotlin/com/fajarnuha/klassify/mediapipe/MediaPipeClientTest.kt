package com.fajarnuha.klassify.mediapipe

import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.fajarnuha.klassify.QuestionSet
import com.fajarnuha.klassify.choice
import com.fajarnuha.klassify.imageInput
import com.fajarnuha.klassify.noul
import com.fajarnuha.klassify.score
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assume.assumeTrue

class MediaPipeClientTest {
    private enum class Topic { CRASH, BILLING }

    private val blocked by noul("The user is blocked from opening the app.")
    private val topic by choice<Topic>("Identify the primary support issue.")
    private val impact by score("How severe is the issue?") { levels("Minor visual glitch", "App cannot be opened") }

    @Test
    fun rejectsUnsupportedInputsBeforeLoadingModel() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val client = MediaPipeClient(context, "absent.litertlm")
        client.use {
            assertFailsWith<IllegalArgumentException> {
                it.evaluate("A crash", QuestionSet.of(blocked), model = "different-model")
            }
            assertFailsWith<IllegalArgumentException> {
                it.evaluate(imageInput(byteArrayOf(1), "image/png"), blocked)
            }
        }
        client.close()
        assertFailsWith<IllegalStateException> { client.evaluate("A crash", blocked) }
        Unit
    }

    @Test
    fun evaluatesMixedQuestionsAndAppReviewRecipe() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val modelName = InstrumentationRegistry.getArguments().getString("modelFile")
        assumeTrue("Supply -e modelFile with a file in the test app's files directory", modelName != null)
        val model = File(context.filesDir, checkNotNull(modelName))
        assertTrue(model.isFile, "Missing test model at $model")
        val started = SystemClock.elapsedRealtime()
        val initialPss = Debug.getPss()
        MediaPipeClient(context, model.absolutePath).use { client ->
            val mixed = client.evaluate("The app crashes every time I open it.", blocked, topic, impact)
            Log.i("KlassifySmoke", "Cold mixed evaluation ${SystemClock.elapsedRealtime() - started} ms. " +
                "PSS ${Debug.getPss()} KiB, up from $initialPss KiB.")
            assertTrue(mixed[blocked].probability in 0.0..1.0)
            assertEquals(Topic.CRASH, mixed[topic].value)
            assertEquals(Topic.entries.toSet(), mixed[topic].probabilities.keys)
            assertTrue(mixed[impact].value in 0.0..1.0)
            assertEquals("App cannot be opened", mixed[impact].legend[1])

            val recipe = instrumentation.context.assets.open("app-review-triage.json").bufferedReader().use {
                Json.parseToJsonElement(it.readText()).jsonObject
            }
            val questions = QuestionSet.fromJson(recipe.getValue("questions").jsonObject)
            val recipeEvaluation = async { client.evaluate(recipe.getValue("state"), questions) }
            val secondEvaluation = async { client.evaluate("My invoice shows a duplicate charge.", topic) }
            assertEquals("bug", recipeEvaluation.await().choice("category").value)
            assertEquals(Topic.BILLING, secondEvaluation.await()[topic].value)
        }
    }
}
