package com.banarasbuzz.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId

// ---------------------------------------------------------------------------------------------
// Gemini (free tier) with a per-phone cap of 20 questions a day.
//
// The key comes from the GEMINI_API_KEY GitHub secret at build time (BuildConfig), never from the
// repo. Use a key from a Google AI Studio project WITHOUT billing: then the worst a leaked key can
// do is use up the free quota, never cost money.
// ---------------------------------------------------------------------------------------------

const val GEMINI_DAILY_LIMIT = 20

/** Extra instruction for voice mode, so answers sound like talking, not like a text message. */
internal const val VOICE_STYLE = """

This is a SPOKEN voice conversation; your reply will be read aloud. Talk like a warm, chatty
Banarasi friend: natural spoken Hindi or Hinglish (match the user), lively and friendly, a little
Banarasi flavour ("अरे भइया", "महादेव की कृपा से") when it fits. Keep it to 2-4 short spoken
sentences. No emojis, no bullet points, no lists, no markdown, no links. Often end with a short
friendly follow-up question to keep the conversation going."""
private const val GEMINI_URL =
    "https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-latest:generateContent"

/** Counts AI answers per calendar day (IST) on this phone. */
object GeminiQuota {
    private fun prefs(c: Context) = c.getSharedPreferences("gemini_quota", Context.MODE_PRIVATE)
    private fun today() = LocalDate.now(ZoneId.of("Asia/Kolkata")).toString()

    fun used(c: Context): Int {
        val p = prefs(c)
        return if (p.getString("day", null) == today()) p.getInt("count", 0) else 0
    }

    fun remaining(c: Context) = (GEMINI_DAILY_LIMIT - used(c)).coerceAtLeast(0)

    fun consume(c: Context) {
        prefs(c).edit().putString("day", today()).putInt("count", used(c) + 1).apply()
    }
}

data class ChatMsg(val fromUser: Boolean, val text: String)

/** Chat history kept for the app session, so it survives leaving and reopening the screen. */
object AssistantChat {
    val messages = mutableStateListOf<ChatMsg>()
    var thinking by mutableStateOf(false)
}

/** Live app data for the model, so it answers from today's panchang/news instead of guessing. */
internal fun groundingPrompt(feed: Feed): String {
    val p = feed.panchang
    val panchang = if (p != null) {
        val tithi = p.tithi.joinToString { (it.nameHi ?: it.name) + " (till " + clockShort(it.endsAt) + ")" }
        val nak = p.nakshatra.joinToString { it.nameHi ?: it.name }
        val rahu = p.rahuKaal?.let { clockShort(it.start) + "-" + clockShort(it.end) } ?: "n/a"
        "Today's Varanasi panchang (${p.date}): vara=${p.vara}; tithi=$tithi; nakshatra=$nak; " +
            "sunrise=${clockShort(p.sunrise)}; sunset=${clockShort(p.sunset)}; rahu kaal=$rahu; " +
            "festivals=${p.festivals.joinToString().ifBlank { "none" }}."
    } else {
        "Today's panchang is not loaded."
    }
    val vrat = feed.observances.take(6).joinToString("; ") { "${it.nameHi ?: it.name} on ${it.date}" }
    val news = varanasiNews(feed.news).take(8).joinToString("\n") { "- ${it.title}" }
    val events = feed.events.take(5).joinToString("; ") { e -> e.name + (e.venue?.let { " at $it" } ?: "") }
    return """
        You are "काशी सहायक" (Kashi Sahayak), the assistant inside the Banaras Buzz app for
        Varanasi (Kashi/Banaras). Reply in the user's language (Hindi, Hinglish or English),
        warmly and briefly: 2-4 short sentences. Use the live data below for timings, news and
        dates and never invent timings or facts. If asked about something unrelated to Varanasi
        or the app, politely bring the conversation back to Varanasi.

        $panchang
        Upcoming vrat/tyohar: ${vrat.ifBlank { "not loaded" }}
        Latest Varanasi headlines:
        ${news.ifBlank { "not loaded" }}
        Events: ${events.ifBlank { "none listed" }}
        The main Ganga Aarti is every evening at Dashashwamedh Ghat, around sunset.
    """.trimIndent()
}

/** One Gemini call. Returns null on any failure (no key, offline, quota, bad response). */
suspend fun askGemini(
    question: String,
    history: List<ChatMsg>,
    feed: Feed,
    voice: Boolean = false,
): String? = withContext(Dispatchers.IO) {
    val key = BuildConfig.GEMINI_API_KEY
    if (key.isBlank()) return@withContext null
    runCatching {
        val contents = JSONArray()
        // Last few turns for follow-up questions, then the new question.
        history.takeLast(6).forEach { m ->
            contents.put(
                JSONObject()
                    .put("role", if (m.fromUser) "user" else "model")
                    .put("parts", JSONArray().put(JSONObject().put("text", m.text)))
            )
        }
        contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", question))))
        val body = JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", groundingPrompt(feed) + if (voice) VOICE_STYLE else "")),
                ),
            )
            .put("contents", contents)
            .put("generationConfig", JSONObject().put("temperature", 0.6).put("maxOutputTokens", 1024))

        val conn = (URL(GEMINI_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-goog-api-key", key)
        }
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        if (conn.responseCode !in 200..299) return@runCatching null
        val root = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val parts = root.optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts") ?: return@runCatching null
        (0 until parts.length())
            .mapNotNull { parts.optJSONObject(it)?.takeIf { p -> !p.optBoolean("thought") }?.optString("text") }
            .joinToString("")
            .trim()
            .ifBlank { null }
    }.getOrNull()
}

private val SUGGESTIONS = listOf(
    "आज की तिथि क्या है?",
    "आज वाराणसी में क्या खास खबर है?",
    "अगला व्रत कब है?",
    "गंगा आरती कितने बजे होती है?",
)

@Composable
fun AssistantScreen(vm: FeedViewModel, actions: AppActions) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var input by remember { mutableStateOf("") }
    var remaining by remember { mutableIntStateOf(GeminiQuota.remaining(context)) }
    val messages = AssistantChat.messages
    var voiceOpen by remember { mutableStateOf(false) }

    fun send(text: String) {
        val q = text.trim()
        if (q.isEmpty() || AssistantChat.thinking) return
        input = ""
        val history = messages.toList()
        messages.add(ChatMsg(true, q))
        if (GeminiQuota.remaining(context) <= 0) {
            messages.add(
                ChatMsg(
                    false,
                    "आज के $GEMINI_DAILY_LIMIT सवाल पूरे हो गए 🙏 कल फिर पूछिए। तब तक पंचांग और खबरें ऐप में देख सकते हैं।",
                )
            )
            return
        }
        AssistantChat.thinking = true
        scope.launch {
            val reply = askGemini(q, history, vm.feed)
            if (reply != null) {
                GeminiQuota.consume(context)
                remaining = GeminiQuota.remaining(context)
                messages.add(ChatMsg(false, reply))
            } else {
                messages.add(
                    ChatMsg(
                        false,
                        if (BuildConfig.GEMINI_API_KEY.isBlank()) "AI सहायक अभी चालू नहीं है।"
                        else "अभी जवाब नहीं मिल पाया। इंटरनेट देखकर दोबारा पूछिए।",
                    )
                )
            }
            AssistantChat.thinking = false
        }
    }

    LaunchedEffect(messages.size, AssistantChat.thinking) {
        val last = messages.size + if (AssistantChat.thinking) 1 else 0
        if (last > 0) listState.animateScrollToItem(last)
    }

    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        ScreenHeader("काशी सहायक", onBack = actions.back) {
            Text(
                "आज बचे: $remaining/$GEMINI_DAILY_LIMIT",
                fontSize = 12.sp,
                color = BB.Muted,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Bubble(
                    ChatMsg(
                        false,
                        "नमस्ते! 🙏 मैं काशी सहायक हूँ। तिथि, व्रत, गंगा आरती या आज की बनारस की खबरों के बारे में पूछिए।",
                    )
                )
            }
            if (messages.isEmpty()) {
                items(SUGGESTIONS) { s ->
                    Text(
                        s,
                        color = BB.Saffron,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0x1AE8751A))
                            .clickable { send(s) }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
            }
            items(messages) { Bubble(it) }
            if (AssistantChat.thinking) item { Bubble(ChatMsg(false, "सोच रहा हूँ…")) }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Voice mode: talk to Gemini
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF7C4DFF))
                    .clickable { voiceOpen = true },
                contentAlignment = Alignment.Center,
            ) {
                Text("🎙️", fontSize = 22.sp)
            }
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("कुछ भी पूछिए…") },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(24.dp),
                maxLines = 4,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = BB.Saffron,
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White,
                ),
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = { send(input) },
                enabled = input.isNotBlank() && !AssistantChat.thinking,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (input.isNotBlank()) BB.Saffron else Color(0xFFD9CFC4)),
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "भेजें", tint = Color.White)
            }
        }
    }
    if (voiceOpen) {
        VoiceMode(
            vm = vm,
            onClose = { voiceOpen = false },
            onQuotaChanged = { remaining = GeminiQuota.remaining(context) },
        )
    }
    }
}

@Composable
private fun Bubble(m: ChatMsg) {
    Box(Modifier.fillMaxWidth(), contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(
            m.text,
            color = if (m.fromUser) Color.White else BB.Ink,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 18.dp, topEnd = 18.dp,
                        bottomStart = if (m.fromUser) 18.dp else 4.dp,
                        bottomEnd = if (m.fromUser) 4.dp else 18.dp,
                    )
                )
                .background(if (m.fromUser) BB.Saffron else Color.White)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

/** Home banner that opens the assistant. */
@Composable
fun AssistantBanner(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF5B2C83), Color(0xFF8E44AD))))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("✨", fontSize = 22.sp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("काशी सहायक से पूछें", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("🎙️ बोलकर या लिखकर — तिथि, व्रत, आज की खबरें", color = Color(0xEEFFFFFF), fontSize = 12.5.sp)
        }
        Text("→", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}
