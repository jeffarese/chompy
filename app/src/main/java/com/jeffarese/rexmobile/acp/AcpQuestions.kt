package com.jeffarese.rexmobile.acp

import kotlinx.serialization.json.*
import kotlin.math.abs

/** Normalized fields from Herdr's form elicitation, never an arbitrary JSON schema. */
internal fun fieldOptions(field: JsonObject): List<JsonObject> = if (field.string("type") == "boolean") {
    listOf(true, false).map { buildJsonObject { put("title", if (it) "Yes" else "No"); put("value", it) } }
} else field.rows("options")

internal fun toggleAnswer(field: JsonObject, current: JsonElement?, value: JsonElement): JsonElement? {
    if (field.string("type") != "array") return value.takeUnless { it == current }
    val selections = (current as? JsonArray).orEmpty()
    val next = if (value in selections) selections - value else selections + value
    return if (next.isEmpty()) null else JsonArray(next)
}

internal class FormIssue(val field: String, override val message: String) : IllegalArgumentException(message)

internal fun validateAnswers(fields: List<JsonObject>, input: Map<String, JsonElement>, complete: Boolean): JsonObject {
    val result = mutableMapOf<String, JsonElement>()
    for (field in fields) {
        val key = field.string("key")
        fun issue(message: String): Nothing = throw FormIssue(field.string("companion").ifBlank { key }, message)
        val note = input[field.string("noteKey")] as? JsonPrimitive
        val other = field.string("other").takeIf { it.isNotBlank() && !note?.contentOrNull.isNullOrBlank() }
        val value = input[key] ?: other?.let(::JsonPrimitive)
        if (value == null) {
            if (field.flag("required")) issue("Choose an answer to continue.")
            continue
        }
        val choices = fieldOptions(field).mapNotNull { it["value"] }
        result[key] = when (field.string("type")) {
            "integer", "number" -> {
                val n = (value as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() } ?: issue("Enter a number.")
                val whole = field.string("type") == "integer"
                if (whole && (abs(n) > 9007199254740991.0 || n % 1.0 != 0.0)) issue("Enter a whole number.")
                if (n < (field.string("minimum").toDoubleOrNull() ?: Double.NEGATIVE_INFINITY)) issue("Enter at least ${field.string("minimum")}.")
                if (n > (field.string("maximum").toDoubleOrNull() ?: Double.POSITIVE_INFINITY)) issue("Enter at most ${field.string("maximum")}.")
                if (whole) JsonPrimitive(n.toLong()) else JsonPrimitive(n)
            }
            "array" -> {
                val array = value as? JsonArray ?: issue("Choose an option.")
                val min = field.number("minItems") ?: 1L
                val max = field.number("maxItems") ?: choices.size.toLong()
                if (array.size < min) issue("Choose at least $min options.")
                if (array.size > max) issue("Choose at most $max options.")
                if (array.any { it !in choices } || array.distinct().size != array.size) issue("Check the selected options.")
                array
            }
            "string", "boolean" -> {
                if (choices.isNotEmpty() && value !in choices) issue("Choose one of the options.")
                if (field.string("type") == "string") {
                    val text = (value as? JsonPrimitive)?.contentOrNull ?: issue("Enter text.")
                    val length = text.codePointCount(0, text.length)
                    val min = field.number("minLength") ?: if (field.flag("required")) 1L else 0L
                    val max = field.number("maxLength") ?: 65536L
                    if (length < min) issue("Enter at least $min characters.")
                    if (length > max || text.length > 65536) issue("Use at most $max characters.")
                }
                value
            }
            else -> issue("This field isn’t supported.")
        }
    }
    if (complete && result.isEmpty()) throw FormIssue("", "Choose an answer, type your own or skip.")
    return JsonObject(result)
}
