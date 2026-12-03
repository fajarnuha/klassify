package com.fajarnuha.klassify.mediapipe

import com.fajarnuha.klassify.ClassificationResult
import com.fajarnuha.klassify.choice
import com.fajarnuha.klassify.imageInput
import com.fajarnuha.klassify.noul
import com.fajarnuha.klassify.score
import com.google.mediapipe.tasks.decision.BooleanQuestion
import com.google.mediapipe.tasks.decision.BooleanResult
import com.google.mediapipe.tasks.decision.ChoiceQuestion
import com.google.mediapipe.tasks.decision.ChoiceResult
import com.google.mediapipe.tasks.decision.ScoreQuestion
import com.google.mediapipe.tasks.decision.ScoreResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

class MediaPipeMappingTest {
    private enum class Topic { APP_CRASH, BILLING }

    private val blocked by noul("The app is unusable.")
    private val topic by choice<Topic>("Identify the topic.")
    private val impact by score("Rate the impact.") { levels("None", "Some", "Severe") }

    @Test
    fun mapsQuestionsFromDslAndJson() {
        assertEquals("The app is unusable.", assertIs<BooleanQuestion>(blocked.json.toMediaPipeQuestion()).condition)
        val choice = assertIs<ChoiceQuestion>(topic.json.toMediaPipeQuestion())
        assertEquals(mapOf("APP_CRASH" to "APP CRASH", "BILLING" to "BILLING"), choice.criteria)
        assertEquals("Identify the topic.", choice.instructions)

        val explicit = Json.parseToJsonElement(
            """{"type":"choice","instructions":{"task":"Route"},"criteria":{"app":"Startup crashes","bill":null}}""",
        ).jsonObject
        val mapped = assertIs<ChoiceQuestion>(explicit.toMediaPipeQuestion())
        assertEquals(mapOf("app" to "Startup crashes", "bill" to "bill"), mapped.criteria)
        assertEquals("""{"task":"Route"}""", mapped.instructions)
        assertEquals(listOf("None", "Some", "Severe"), assertIs<ScoreQuestion>(impact.json.toMediaPipeQuestion()).rubric)
    }

    @Test
    fun preservesTypedAnswersAndZeroBasedScore() {
        val answers = buildJsonObject {
            put("blocked", BooleanResult(false, 0.75f, 0.5f).toKlassifyAnswer())
            put("topic", ChoiceResult("APP_CRASH", mapOf("BILLING" to 0.25f, "APP_CRASH" to 0.75f), 0.5f)
                .toKlassifyAnswer(setOf("APP_CRASH", "BILLING")))
            put("impact", ScoreResult("Severe", 0.625f, listOf(0.25f, 0.25f, 0.5f), 0.5f)
                .toKlassifyAnswer(listOf("None", "Some", "Severe")))
        }
        val result = ClassificationResult(buildJsonObject { put("answers", answers) })
        assertEquals(0.75, result[blocked].probability)
        assertEquals(Topic.APP_CRASH, result[topic].value)
        assertEquals(mapOf(Topic.APP_CRASH to 0.75, Topic.BILLING to 0.25), result[topic].probabilities)
        assertEquals(1.25, result[impact].value)
        assertEquals(mapOf(0 to "None", 1 to "Some", 2 to "Severe"), result[impact].legend)
        assertEquals(mapOf(0 to 0.25, 1 to 0.25, 2 to 0.5), result[impact].probabilities)
    }

    @Test
    fun acceptsTextAndStructuredJsonAndRejectsImageInput() {
        assertEquals("Crash on launch", JsonPrimitive("Crash on launch").toMediaPipeText())
        assertEquals("""{"rating":1}""", Json.parseToJsonElement("""{ "rating": 1 }""").toMediaPipeText())
        assertEquals("[1,2]", Json.parseToJsonElement("[1, 2]").toMediaPipeText())
        assertFailsWith<IllegalArgumentException> { JsonPrimitive(" ").toMediaPipeText() }
        assertFailsWith<IllegalArgumentException> { JsonPrimitive(1).toMediaPipeText() }
        assertFailsWith<IllegalArgumentException> {
            JsonArray(listOf(JsonPrimitive("Description"), imageInput(byteArrayOf(1), "image/png"))).toMediaPipeText()
        }
    }
}
