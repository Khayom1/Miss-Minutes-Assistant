package com.khayom1.missminutes.mcp

import com.khayom1.missminutes.ai.sanitizeApprovalDisplayText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Validates the bounded top-level MCP argument envelope and creates a UI-safe preview.
 * Secret-like field names are redacted before their values can reach an approval dialog.
 */
internal fun remoteMcpArgumentPreview(
    argumentsJson: String,
    schema: JsonObject
): List<String>? {
    if (argumentsJson.length !in 2..2_000 || schema.toString().length > 8_192) return null
    val values = runCatching { Json.parseToJsonElement(argumentsJson).jsonObject }.getOrNull()
        ?: return null
    if (values.size > MAX_PREVIEW_FIELDS) return null

    val properties = runCatching { schema["properties"]?.jsonObject }.getOrNull().orEmpty()
    val required = runCatching {
        schema["required"] as? JsonArray
    }.getOrNull().orEmpty().mapNotNull { item ->
        runCatching { item.jsonPrimitive.contentOrNull }.getOrNull()
    }.toSet()
    if (!values.keys.containsAll(required)) return null

    val additionalProperties = runCatching {
        schema["additionalProperties"]?.jsonPrimitive?.booleanOrNull
    }.getOrNull()
    if (additionalProperties == false && values.keys.any { it !in properties }) return null

    val preview = values.toSortedMap().map { (name, value) ->
        val fieldSchema = runCatching { properties[name]?.jsonObject }.getOrNull()
        val expectedType = runCatching {
            fieldSchema?.get("type")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        if (!matchesSupportedType(value, expectedType)) return null

        val safeValue = if (SENSITIVE_FIELD.containsMatchIn(name)) {
            "[redacted]"
        } else {
            val raw = value.toString()
            val maxLength = runCatching {
                fieldSchema?.get("maxLength")?.jsonPrimitive?.content?.toIntOrNull()
            }.getOrNull()
            if (maxLength != null && value is JsonPrimitive && value.isString &&
                value.content.length > maxLength
            ) return null
            sanitizeApprovalDisplayText(raw, MAX_PREVIEW_VALUE_CHARS)
        }
        val safeName = sanitizeApprovalDisplayText(name, 40).ifBlank { return null }
        "$safeName: $safeValue".take(MAX_PREVIEW_LINE_CHARS)
    }
    return preview.takeIf { it.size <= MAX_PREVIEW_FIELDS }
}

private fun matchesSupportedType(value: kotlinx.serialization.json.JsonElement, expected: String?): Boolean =
    when (expected) {
        null -> true
        "string" -> value is JsonPrimitive && value.isString
        "boolean" -> value is JsonPrimitive && !value.isString && value.booleanOrNull != null
        "integer", "number" -> value is JsonPrimitive && !value.isString && value.doubleOrNull != null
        "object" -> value is JsonObject
        "array" -> value is JsonArray
        "null" -> value is JsonPrimitive && value.toString() == "null"
        else -> false
    }

private val SENSITIVE_FIELD = Regex(
    "(?i)(password|passwd|secret|token|credential|api[_-]?key|authorization|otp|pin|one[_-]?time[_-]?code)"
)
private const val MAX_PREVIEW_FIELDS = 8
private const val MAX_PREVIEW_VALUE_CHARS = 80
private const val MAX_PREVIEW_LINE_CHARS = 140
