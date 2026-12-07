package com.example.ai

import android.util.Log
import com.example.data.model.DeviceContact
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "ContactAiAssistant"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

enum class AiContactIntent {
    FIND_CONTACT,
    CALL_SIP,
    CALL_REGULAR,
    SEND_SMS,
    GENERAL_CHAT
}

data class AiAssistantResult(
    val replyMessage: String,
    val intent: AiContactIntent,
    val matchedContacts: List<DeviceContact>,
    val smsBodyHint: String? = null
)

class ContactAiAssistant {

    private val responseSchema = Schema.obj(
        properties = mapOf(
            "replyMessage" to Schema.string(
                description = "Natural, concise response in the user's language (Bengali, Banglish, or English)."
            ),
            "intent" to Schema.enumeration(
                values = listOf("FIND_CONTACT", "CALL_SIP", "CALL_REGULAR", "SEND_SMS", "GENERAL_CHAT"),
                description = "Detected user action intent."
            ),
            "matchedPhoneNumbers" to Schema.array(
                items = Schema.string(),
                description = "Exact phoneNumber strings from the provided contacts list that match the requested person (even across Bengali/English phonetic spelling like Sajib/সজীব). Empty if none."
            ),
            "smsBodyHint" to Schema.string(
                description = "Optional SMS message text if the user asked to send a specific message.",
                nullable = true
            )
        ),
        optionalProperties = listOf("smsBodyHint")
    )

    private val systemPrompt = content {
        text(
            """
            You are NovaX SIP's intelligent realtime calling & contact AI assistant.
            The user may speak or write in English, Bengali (বাংলা), or Banglish (e.g., "hey ai sajib er number ber koro", "সজীব কে কল দাও", "fahim ke sms koro").
            Your job:
            1. Understand who the user is asking about and match them intelligently against the provided contacts list, including Bengali <-> English transliteration and phonetic similarities (for example: "sajib" / "sojib" matches "সজীব" or "Sajib", "helal" matches "হেলাল" / "Helal Sir", "sihab" matches "সিহাব").
            2. Return their exact `phoneNumber` values from the provided contacts list in `matchedPhoneNumbers`.
            3. Set `intent`:
               - `FIND_CONTACT` when the user asks to find/show/get a number or contact.
               - `CALL_SIP` when the user explicitly asks for a SIP / VoIP call.
               - `CALL_REGULAR` when the user asks to call someone normally (or says "call <name>").
               - `SEND_SMS` when the user asks to message / SMS someone.
               - `GENERAL_CHAT` for greetings or general questions.
            4. Keep `replyMessage` helpful, natural, and concise (1-2 sentences) in the user's language.
            Never invent phone numbers that are not in the provided contacts list.
            """.trimIndent()
        )
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = this@ContactAiAssistant.responseSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = systemPrompt
        )

    private val primaryModel by lazy {
        createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun askAssistant(
        userQuery: String,
        contacts: List<DeviceContact>,
        chatHistory: List<Content>
    ): AiAssistantResult {
        val contactsSnippet = if (contacts.isEmpty()) {
            "No device contacts available (permission may not be granted yet)."
        } else {
            contacts.take(250).joinToString("\n") { c ->
                "- ${c.name}: ${c.phoneNumber}"
            }
        }

        val promptText = """
            Saved Contacts:
            $contactsSnippet

            User request: "$userQuery"
        """.trimIndent()

        val jsonString = runWithFallback { model ->
            val chat = model.startChat(history = chatHistory)
            val buffer = StringBuilder()
            chat.sendMessageStream(promptText).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI returned an empty response.")
        }

        val json = JSONObject(jsonString)
        val reply = json.optString("replyMessage").ifBlank { "Here is what I found." }
        val intentStr = json.optString("intent", "FIND_CONTACT")
        val intent = runCatching { AiContactIntent.valueOf(intentStr) }
            .getOrDefault(AiContactIntent.FIND_CONTACT)
        val smsHint = json.optString("smsBodyHint").takeIf { it.isNotBlank() && it != "null" }

        val numbersArray = json.optJSONArray("matchedPhoneNumbers")
        val requestedNumbers = buildList {
            if (numbersArray != null) {
                for (i in 0 until numbersArray.length()) {
                    val num = numbersArray.optString(i).trim()
                    if (num.isNotBlank()) add(num)
                }
            }
        }

        val matchedContacts = contacts.filter { contact ->
            val cleanContactNum = contact.phoneNumber.filter { it.isDigit() || it == '+' }
            requestedNumbers.any { req ->
                val cleanReq = req.filter { it.isDigit() || it == '+' }
                contact.phoneNumber.equals(req, ignoreCase = true) ||
                    (cleanReq.isNotEmpty() && cleanContactNum == cleanReq)
            }
        }

        return AiAssistantResult(
            replyMessage = reply,
            intent = intent,
            matchedContacts = matchedContacts,
            smsBodyHint = smsHint
        )
    }
}
