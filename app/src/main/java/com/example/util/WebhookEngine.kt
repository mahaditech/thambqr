package com.example.util

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class WebhookPayloadContext(
    val data: String,
    val format: String,
    val count: Int,
    val title: String = "",
    val timestampMs: Long = System.currentTimeMillis()
) {
    val isoTimestamp: String
        get() {
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            return sdf.format(Date(timestampMs))
        }

    val deviceModel: String
        get() = Build.MODEL.orEmpty().ifBlank { "Android" }
}

data class ParsedWebhookRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val body: String?
)

data class WebhookResult(
    val success: Boolean,
    val statusCode: Int?,
    val statusMessage: String,
    val responsePreview: String,
    val durationMs: Long,
    val error: String? = null
) {
    val displayStatus: String
        get() = when {
            statusCode != null -> "$statusCode ${statusMessage.ifBlank { if (success) "OK" else "Error" }}".trim()
            else -> error ?: "Failed"
        }
}

object WebhookEngine {

    // Escape both braces so Android's ICU regex engine never throws PatternSyntaxException.
    private val PLACEHOLDER_REGEX = Regex("""\$\{\s*([a-zA-Z0-9_]+)\s*\}""")

    val SAMPLE_TEMPLATE =
        """curl -X POST "https://httpbin.org/post" -H "Content-Type: application/json" -d '{"title":"${'$'}{title}","data":"${'$'}{data}","format":"${'$'}{format}","time":"${'$'}{iso}","count":${'$'}{count}}'"""

    val PLACEHOLDERS = listOf(
        "\${data}",
        "\${title}",
        "\${raw}",
        "\${format}",
        "\${iso}",
        "\${timestamp}",
        "\${count}",
        "\${device}"
    )

    fun parseTemplate(rawInput: String, ctx: WebhookPayloadContext): Result<ParsedWebhookRequest> = runCatching {
        parseTemplateInternal(rawInput, ctx)
    }

    private fun parseTemplateInternal(rawInput: String, ctx: WebhookPayloadContext): ParsedWebhookRequest {
        val cleaned = rawInput
            .replace("\\\r\n", " ")
            .replace("\\\n", " ")
            .trim()
        if (cleaned.isEmpty()) {
            throw IllegalArgumentException("Enter a URL or curl command")
        }

        val isCurl = cleaned.startsWith("curl ", ignoreCase = true) || cleaned.equals("curl", ignoreCase = true)
        if (!isCurl) {
            val resolvedUrl = substitute(cleaned, ctx, Mode.URL).replace(" ", "%20")
            if (!isAllowedHttpUrl(resolvedUrl)) {
                throw IllegalArgumentException("URL must start with https:// or http://")
            }
            return ParsedWebhookRequest(
                method = "GET",
                url = resolvedUrl,
                headers = emptyMap(),
                body = null
            )
        }

        val tokens = tokenizeShell(cleaned)
        if (tokens.isEmpty()) {
            throw IllegalArgumentException("Invalid curl command")
        }

        var method: String? = null
        var url: String? = null
        val headers = linkedMapOf<String, String>()
        var body: String? = null

        var i = if (tokens[0].equals("curl", ignoreCase = true)) 1 else 0
        while (i < tokens.size) {
            val token = tokens[i]
            when {
                token == "-X" || token == "--request" -> {
                    if (i + 1 < tokens.size) {
                        method = tokens[++i].uppercase(Locale.US)
                    }
                }
                token.startsWith("-X") && token.length > 2 -> {
                    method = token.substring(2).uppercase(Locale.US)
                }
                token == "-H" || token == "--header" -> {
                    if (i + 1 < tokens.size) {
                        val headerLine = tokens[++i]
                        val colon = headerLine.indexOf(':')
                        if (colon > 0) {
                            val key = headerLine.substring(0, colon)
                                .replace("\r", "")
                                .replace("\n", "")
                                .trim()
                            val value = substitute(headerLine.substring(colon + 1).trim(), ctx, Mode.PLAIN)
                                .replace("\r", "")
                                .replace("\n", "")
                            if (key.isNotEmpty()) {
                                headers[key] = value
                            }
                        }
                    }
                }
                token == "-d" || token == "--data" || token == "--data-raw" || token == "--data-binary" -> {
                    if (i + 1 < tokens.size) {
                        val rawBody = tokens[++i]
                        val bodyMode = if (rawBody.trimStart().startsWith("{") || rawBody.trimStart().startsWith("[")) {
                            Mode.JSON
                        } else {
                            Mode.PLAIN
                        }
                        body = substitute(rawBody, ctx, bodyMode)
                    }
                }
                token == "--url" -> {
                    if (i + 1 < tokens.size) {
                        url = substitute(tokens[++i], ctx, Mode.URL).replace(" ", "%20")
                    }
                }
                token.startsWith("http://", ignoreCase = true) ||
                    token.startsWith("https://", ignoreCase = true) -> {
                    if (url == null) {
                        url = substitute(token, ctx, Mode.URL).replace(" ", "%20")
                    }
                }
            }
            i++
        }

        val finalUrl = url ?: throw IllegalArgumentException("No http(s) URL found in curl command")
        if (!isAllowedHttpUrl(finalUrl)) {
            throw IllegalArgumentException("Only https:// and http:// URLs are allowed")
        }

        val finalMethod = method ?: if (body != null) "POST" else "GET"
        val hasContentType = headers.keys.any { it.equals("Content-Type", ignoreCase = true) }
        if (body != null && !hasContentType && (body.trimStart().startsWith("{") || body.trimStart().startsWith("["))) {
            headers["Content-Type"] = "application/json"
        }

        return ParsedWebhookRequest(
            method = finalMethod,
            url = finalUrl,
            headers = headers,
            body = body
        )
    }

    suspend fun execute(rawTemplate: String, ctx: WebhookPayloadContext): WebhookResult =
        withContext(Dispatchers.IO) {
            val startMs = System.currentTimeMillis()
            val parsed = parseTemplate(rawTemplate, ctx).getOrElse { err ->
                return@withContext WebhookResult(
                    success = false,
                    statusCode = null,
                    statusMessage = "",
                    responsePreview = "",
                    durationMs = 0L,
                    error = err.message ?: "Invalid template"
                )
            }

            var conn: HttpURLConnection? = null
            try {
                val targetUri = URI(parsed.url)
                conn = (targetUri.toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = parsed.method
                    connectTimeout = 8_000
                    readTimeout = 10_000
                    instanceFollowRedirects = true
                    doInput = true
                    parsed.headers.forEach { (k, v) ->
                        setRequestProperty(k, v)
                    }
                    if (parsed.body != null && parsed.method != "GET" && parsed.method != "HEAD") {
                        doOutput = true
                        outputStream.use { out ->
                            out.write(parsed.body.toByteArray(Charsets.UTF_8))
                            out.flush()
                        }
                    }
                }

                val code = conn.responseCode
                val message = conn.responseMessage.orEmpty()
                val stream = if (code in 200..399) conn.inputStream else conn.errorStream
                val preview = stream?.use { input ->
                    val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
                    val buffer = CharArray(2048)
                    val read = reader.read(buffer)
                    if (read > 0) String(buffer, 0, read).trim() else ""
                }.orEmpty()

                WebhookResult(
                    success = code in 200..299,
                    statusCode = code,
                    statusMessage = message,
                    responsePreview = preview,
                    durationMs = System.currentTimeMillis() - startMs
                )
            } catch (e: Exception) {
                WebhookResult(
                    success = false,
                    statusCode = null,
                    statusMessage = "",
                    responsePreview = "",
                    durationMs = System.currentTimeMillis() - startMs,
                    error = e.localizedMessage ?: e.javaClass.simpleName
                )
            } finally {
                conn?.disconnect()
            }
        }

    private enum class Mode { URL, JSON, PLAIN }

    private fun substitute(template: String, ctx: WebhookPayloadContext, mode: Mode): String {
        return PLACEHOLDER_REGEX.replace(template) { match ->
            val rawValue = when (match.groupValues[1].lowercase(Locale.US)) {
                "data", "qr", "value", "code" -> ctx.data
                "raw" -> return@replace ctx.data
                "title", "batch", "batch_title" -> ctx.title
                "format", "type" -> ctx.format
                "timestamp", "ts" -> ctx.timestampMs.toString()
                "iso", "time" -> ctx.isoTimestamp
                "count", "index" -> ctx.count.toString()
                "device" -> ctx.deviceModel
                else -> match.value
            }
            when (mode) {
                Mode.URL -> URLEncoder.encode(rawValue, "UTF-8").replace("+", "%20")
                Mode.JSON -> escapeJsonString(rawValue)
                Mode.PLAIN -> rawValue
            }
        }
    }

    private fun escapeJsonString(value: String): String {
        val sb = StringBuilder(value.length + 8)
        for (ch in value) {
            when {
                ch == '\\' -> sb.append("\\\\")
                ch == '"' -> sb.append("\\\"")
                ch == '\n' -> sb.append("\\n")
                ch == '\r' -> sb.append("\\r")
                ch == '\t' -> sb.append("\\t")
                ch == '\b' -> sb.append("\\b")
                ch == '\u000C' -> sb.append("\\f")
                ch.code < 0x20 -> sb.append(String.format(Locale.US, "\\u%04x", ch.code))
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun isAllowedHttpUrl(url: String): Boolean {
        return runCatching {
            val uri = URI(url)
            val scheme = uri.scheme?.lowercase(Locale.US)
            (scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }

    private fun tokenizeShell(input: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        var inSingle = false
        var inDouble = false
        var escaped = false

        for (rawCh in input) {
            // Normalize smart quotes from mobile keyboards/chats when acting as shell delimiters
            val ch = when (rawCh) {
                '\u2018', '\u2019' -> '\''
                '\u201C', '\u201D' -> '"'
                else -> rawCh
            }
            when {
                escaped -> {
                    current.append(rawCh)
                    escaped = false
                }
                ch == '\\' && !inSingle -> {
                    escaped = true
                }
                ch == '\'' && !inDouble -> {
                    inSingle = !inSingle
                }
                ch == '"' && !inSingle -> {
                    inDouble = !inDouble
                }
                ch.isWhitespace() && !inSingle && !inDouble -> {
                    if (current.isNotEmpty()) {
                        tokens.add(current.toString())
                        current.clear()
                    }
                }
                else -> current.append(rawCh)
            }
        }
        if (current.isNotEmpty()) {
            tokens.add(current.toString())
        }
        return tokens
    }
}
