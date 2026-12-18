package tripmate

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class TripMateOpenAiCompletionClient(private val model: String = "gpt-4.1") {
    suspend fun complete(instructions: String, input: String): String {
        val apiKey = System.getenv("OPENAI_API_KEY")?.takeIf(String::isNotBlank)
            ?: error("OPENAI_API_KEY не задан.")
        val requestBody = buildJsonObject {
            put("model", model)
            put("instructions", instructions)
            put("input", input)
            put("max_output_tokens", 500)
        }
        val client = HttpClient(CIO)
        try {
            val response = client.post("https://api.openai.com/v1/responses") {
                header("Authorization", "Bearer $apiKey")
                contentType(ContentType.Application.Json)
                setBody(requestBody.toString())
            }
            val responseText = response.bodyAsText().replace(apiKey, "[REDACTED]")
            val parsed = runCatching { Json.parseToJsonElement(responseText).jsonObject }.getOrNull()
            if (response.status.value !in 200..299) {
                val message = parsed?.get("error")?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                error("OpenAI API вернул HTTP ${response.status.value}" + (message?.let { ": $it" } ?: "."))
            }
            return extractText(parsed ?: error("Не удалось разобрать ответ OpenAI."))
        } finally {
            client.close()
        }
    }

    private fun extractText(response: JsonObject): String = response["output"]?.jsonArray.orEmpty()
        .flatMap { item -> item.jsonObject["content"]?.jsonArray.orEmpty() }
        .filter { it.jsonObject["type"]?.jsonPrimitive?.contentOrNull == "output_text" }
        .mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
        .joinToString("\n")
        .ifBlank { "Модель не вернула текстовый ответ." }
}
