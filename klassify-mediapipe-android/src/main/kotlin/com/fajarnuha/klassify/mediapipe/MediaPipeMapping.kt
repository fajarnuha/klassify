package com.fajarnuha.klassify.mediapipe

import com.google.mediapipe.tasks.decision.BooleanQuestion
import com.google.mediapipe.tasks.decision.BooleanResult
import com.google.mediapipe.tasks.decision.ChoiceQuestion
import com.google.mediapipe.tasks.decision.ChoiceResult
import com.google.mediapipe.tasks.decision.DecisionQuestion
import com.google.mediapipe.tasks.decision.ScoreQuestion
import com.google.mediapipe.tasks.decision.ScoreResult
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal fun JsonElement.toMediaPipeText(): String {
    require(this is JsonPrimitive && isString && content.isNotBlank() || this is JsonObject || this is JsonArray) {
        "State must be a nonblank string, object, or array"
    }
    require(!containsImage()) { "MediaPipeClient accepts text and JSON without image input" }
    return asText()
}

private fun JsonElement.containsImage(): Boolean = when (this) {
    is JsonObject -> this["type"] == JsonPrimitive("image_url") || values.any { it.containsImage() }
    is JsonArray -> any { it.containsImage() }
    is JsonPrimitive -> false
}

private fun JsonElement.asText(): String = if (this is JsonPrimitive && isString) content else toString()

internal fun JsonObject.toMediaPipeQuestion(): DecisionQuestion {
    val instructions = getValue("instructions").asText()
    val criteria = get("criteria")
    return when (getValue("type").jsonPrimitive.content) {
        "noul" -> {
            val descriptions = criteria as? JsonObject
            val condition = if (descriptions.isNullOrEmpty()) instructions else "$instructions\n\nCriteria: $descriptions"
            BooleanQuestion(condition)
        }
        "choice" -> ChoiceQuestion(
            criteria = getValue("criteria").jsonObject.mapValues { (key, value) ->
                value.takeUnless { it == JsonNull }?.asText()?.takeIf(String::isNotBlank)
                    ?: key.replace('_', ' ').replace('-', ' ').takeIf(String::isNotBlank) ?: key
            },
            instructions = instructions,
        )
        "score" -> ScoreQuestion(getValue("criteria").jsonArray.map { it.asText() }, instructions = instructions)
        else -> error("Unknown Klassify question type")
    }
}

internal fun BooleanResult.toKlassifyAnswer(): JsonObject = buildJsonObject {
    put("type", "noul")
    put("noul", probabilityTrue.toDouble())
}

internal fun ChoiceResult.toKlassifyAnswer(keys: Set<String>): JsonObject {
    check(selectedKey in keys && probabilities.keys == keys) { "MediaPipe returned unexpected choice keys" }
    return buildJsonObject {
        put("type", "choice")
        put("choice", selectedKey)
        put("confidence", confidence.toDouble())
        put("probabilities", buildJsonObject { keys.forEach { put(it, probabilities.getValue(it).toDouble()) } })
    }
}

internal fun ScoreResult.toKlassifyAnswer(rubric: List<String>): JsonObject {
    check(probabilities.size == rubric.size) { "MediaPipe returned an unexpected number of rubric probabilities" }
    return buildJsonObject {
        put("type", "score")
        put("score", probabilities.withIndex().sumOf { (index, probability) -> index * probability.toDouble() })
        put("confidence", confidence.toDouble())
        put("probabilities", buildJsonObject {
            probabilities.forEachIndexed { index, probability -> put(index.toString(), probability.toDouble()) }
        })
        put("legend", buildJsonObject { rubric.forEachIndexed { index, description -> put(index.toString(), description) } })
    }
}
