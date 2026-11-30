package com.khayom1.missminutes.mcp

import java.text.Normalizer
import com.khayom1.missminutes.ai.sanitizeApprovalDisplayText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Validates a bounded MCP argument envelope and creates a UI-safe preview.
 * Secret-like names are redacted recursively before values can reach an approval dialog.
 */
internal fun remoteMcpArgumentPreview(
    argumentsJson: String,
    schema: JsonObject
): List<String>? {
    if (argumentsJson.length !in 2..2_000 || schema.toString().length > 8_192) return null
    val values = runCatching { Json.parseToJsonElement(argumentsJson).jsonObject }.getOrNull()
        ?: return null
    if (values.size > MAX_PREVIEW_FIELDS) return null

    val properties = schema["properties"]?.let { it as? JsonObject ?: return null } ?: EMPTY_SCHEMA
    val required = readRequired(schema) ?: return null
    if (!values.keys.containsAll(required)) return null
    val additionalSchema = schema["additionalProperties"] as? JsonObject
    val additionalAllowed = when (val additional = schema["additionalProperties"]) {
        null -> true
        is JsonObject -> true
        is JsonPrimitive -> additional.booleanOrNull ?: return null
        else -> return null
    }
    if (!additionalAllowed && values.keys.any { it !in properties }) return null

    val preview = values.toSortedMap().map { (name, value) ->
        val fieldSchema = (properties[name] as? JsonObject) ?: additionalSchema ?: EMPTY_SCHEMA
        val safeValue = previewJsonValue(name, value, fieldSchema, depth = 0) ?: return null
        val safeName = sanitizeApprovalDisplayText(name, 40).ifBlank { return null }
        "$safeName: $safeValue".take(MAX_PREVIEW_LINE_CHARS)
    }
    return preview.takeIf { it.size <= MAX_PREVIEW_FIELDS }
}

private fun previewJsonValue(
    fieldName: String,
    value: JsonElement,
    schema: JsonObject,
    depth: Int
): String? {
    if (depth > MAX_PREVIEW_DEPTH) return null
    val expectedType = schema["type"]?.let {
        (it as? JsonPrimitive)?.takeIf { primitive -> primitive.isString }?.contentOrNull ?: return null
    }
    if (!matchesSupportedType(value, expectedType)) return null
    if (schema["enum"] != null) {
        val allowed = schema["enum"] as? JsonArray ?: return null
        if (value !in allowed) return null
    }
    if (isSensitiveFieldName(fieldName)) return "[redacted]"
    if (value is JsonPrimitive && value.isString && containsSecretLikeValue(value.content)) return "[redacted]"

    return when (value) {
        is JsonObject -> {
            if (value.size > MAX_PREVIEW_FIELDS) return null
            val properties = schema["properties"]?.let { it as? JsonObject ?: return null } ?: EMPTY_SCHEMA
            val required = readRequired(schema) ?: return null
            if (!value.keys.containsAll(required)) return null
            val additionalSchema = schema["additionalProperties"] as? JsonObject
            val additionalAllowed = when (val additional = schema["additionalProperties"]) {
                null -> true
                is JsonObject -> true
                is JsonPrimitive -> additional.booleanOrNull ?: return null
                else -> return null
            }
            if (!additionalAllowed && value.keys.any { it !in properties }) return null
            val fields = value.toSortedMap().map { (name, child) ->
                val childSchema = (properties[name] as? JsonObject) ?: additionalSchema ?: EMPTY_SCHEMA
                val safeName = sanitizeApprovalDisplayText(name, 40).ifBlank { return null }
                val safeChild = previewJsonValue(name, child, childSchema, depth + 1) ?: return null
                "$safeName: $safeChild"
            }
            "{${fields.joinToString(", ")}}"
        }
        is JsonArray -> {
            if (value.size > MAX_PREVIEW_FIELDS) return null
            val itemSchema = schema["items"]?.let { it as? JsonObject ?: return null } ?: EMPTY_SCHEMA
            val items = value.map { item ->
                previewJsonValue(fieldName, item, itemSchema, depth + 1) ?: return null
            }
            "[${items.joinToString(", ")}]"
        }
        is JsonPrimitive -> {
            when (expectedType ?: inferPrimitiveType(value) ?: return null) {
                "string" -> {
                    if (!value.isString) return null
                    val content = value.content
                    if (schema.containsKey("maxLength")) {
                        val max = schemaInt(schema, "maxLength") ?: return null
                        if (content.length > max) return null
                    }
                    if (schema.containsKey("minLength")) {
                        val min = schemaInt(schema, "minLength") ?: return null
                        if (content.length < min) return null
                    }
                    sanitizeApprovalDisplayText(value.toString(), MAX_PREVIEW_VALUE_CHARS)
                }
                "boolean" -> {
                    if (value.isString || value.booleanOrNull == null) return null
                    value.toString()
                }
                "integer" -> {
                    if (value.isString) return null
                    val number = value.longOrNull ?: return null
                    if (schema.containsKey("minimum")) {
                        val minimum = schemaNumber(schema, "minimum") ?: return null
                        if (number.toDouble() < minimum) return null
                    }
                    if (schema.containsKey("maximum")) {
                        val maximum = schemaNumber(schema, "maximum") ?: return null
                        if (number.toDouble() > maximum) return null
                    }
                    number.toString()
                }
                "number" -> {
                    if (value.isString) return null
                    val number = value.doubleOrNull ?: return null
                    if (schema.containsKey("minimum")) {
                        val minimum = schemaNumber(schema, "minimum") ?: return null
                        if (number < minimum) return null
                    }
                    if (schema.containsKey("maximum")) {
                        val maximum = schemaNumber(schema, "maximum") ?: return null
                        if (number > maximum) return null
                    }
                    value.toString()
                }
                "null" -> if (value.toString() == "null") "null" else return null
                else -> return null
            }
        }
        else -> return null
    }
}

private fun matchesSupportedType(value: JsonElement, expected: String?): Boolean = when (expected) {
    null -> true
    "string" -> value is JsonPrimitive && value.isString
    "boolean" -> value is JsonPrimitive && !value.isString && value.booleanOrNull != null
    "integer" -> value is JsonPrimitive && !value.isString && value.longOrNull != null
    "number" -> value is JsonPrimitive && !value.isString && value.doubleOrNull != null
    "object" -> value is JsonObject
    "array" -> value is JsonArray
    "null" -> value is JsonPrimitive && value.toString() == "null"
    else -> false
}

private fun inferPrimitiveType(value: JsonPrimitive): String? = when {
    value.isString -> "string"
    value.booleanOrNull != null -> "boolean"
    value.toString() == "null" -> "null"
    value.longOrNull != null -> "integer"
    value.doubleOrNull != null -> "number"
    else -> null
}

private fun readRequired(schema: JsonObject): Set<String>? {
    val required = schema["required"] ?: return emptySet()
    val array = required as? JsonArray ?: return null
    return array.map { item ->
        val primitive = item as? JsonPrimitive ?: return null
        if (!primitive.isString) return null
        primitive.content
    }.toSet()
}

private fun schemaInt(schema: JsonObject, key: String): Int? =
    runCatching { schema[key]?.jsonPrimitive?.content?.toInt() }.getOrNull()

private fun schemaNumber(schema: JsonObject, key: String): Double? =
    runCatching { schema[key]?.jsonPrimitive?.doubleOrNull }.getOrNull()

private fun containsSecretLikeValue(value: String): Boolean = SECRET_VALUE_PATTERNS.any {
    it.containsMatchIn(value)
}

private val SECRET_VALUE_PATTERNS = listOf(
    Regex("""-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----"""),
    Regex("""\b(?:AKIA|ASIA)[0-9A-Z]{16}\b"""),
    Regex("""\bgh[pousr]_[A-Za-z0-9_]{20,}\b"""),
    Regex("""\bgithub_pat_[A-Za-z0-9_]{20,}\b"""),
    Regex("""\bsk-(?:proj-)?[A-Za-z0-9_-]{24,}\b"""),
    Regex("""\bsk-ant-api\d{2}-[A-Za-z0-9_-]{20,}\b"""),
    Regex("""\bxox[baprs]-[A-Za-z0-9-]{10,}\b"""),
    Regex("""\bAIza[0-9A-Za-z_-]{35}\b"""),
    Regex("""\bBearer\s+[A-Za-z0-9._-]{30,}\b""", RegexOption.IGNORE_CASE)
)

private val EMPTY_SCHEMA = JsonObject(emptyMap())
private val SENSITIVE_FIELD_TOKENS = listOf(
    "password", "passwd", "passphrase", "secret", "token", "credential",
    "apikey", "privatekey", "accesskey", "authorization", "otp", "pin",
    "onetimecode", "cvv", "cvc", "cardnumber", "accountnumber"
)

private val FIELD_NAME_CONFUSABLES = mapOf(
    'а' to 'a', 'А' to 'A', 'е' to 'e', 'Е' to 'E',
    'о' to 'o', 'О' to 'O', 'р' to 'p', 'Р' to 'P',
    'с' to 'c', 'С' to 'C', 'х' to 'x', 'Х' to 'X',
    'у' to 'y', 'У' to 'Y', 'і' to 'i', 'І' to 'I',
    'ј' to 'j', 'Ј' to 'J', 'ѕ' to 's', 'Ѕ' to 'S',
    'ӏ' to 'l', 'Α' to 'A', 'α' to 'a', 'Β' to 'B',
    'β' to 'b', 'Ε' to 'E', 'ε' to 'e', 'Ζ' to 'Z',
    'ζ' to 'z', 'Η' to 'H', 'η' to 'n', 'Ι' to 'I',
    'ι' to 'i', 'Κ' to 'K', 'κ' to 'k', 'Μ' to 'M',
    'μ' to 'u', 'Ν' to 'N', 'ν' to 'v', 'Ο' to 'O',
    'ο' to 'o', 'Ρ' to 'P', 'ρ' to 'p', 'Τ' to 'T',
    'τ' to 't', 'Υ' to 'Y', 'υ' to 'u', 'Χ' to 'X',
    'χ' to 'x'
)

private fun isSensitiveFieldName(fieldName: String): Boolean {
    val normalized = Normalizer.normalize(fieldName, Normalizer.Form.NFKC)
    val confusableFolded = normalized.map { FIELD_NAME_CONFUSABLES[it] ?: it }.joinToString("")
    val compact = confusableFolded.asSequence()
        .filterNot {
            Character.isIdentifierIgnorable(it) ||
                Character.getType(it) == Character.FORMAT.toInt() ||
                it.isISOControl()
        }
        .filter { it.isLetterOrDigit() }
        .joinToString("")
        .lowercase()
    return SENSITIVE_FIELD_TOKENS.any { token -> compact.contains(token) }
}

private const val MAX_PREVIEW_FIELDS = 8
private const val MAX_PREVIEW_DEPTH = 4
private const val MAX_PREVIEW_VALUE_CHARS = 120
private const val MAX_PREVIEW_LINE_CHARS = 140
