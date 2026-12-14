package com.banarasbuzz.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// Voice mode for Kashi Sahayak: speak a question (Hindi/Hinglish), Gemini answers in a chatty
// spoken style, the phone reads it aloud, then listens again, so it feels like a conversation.
// Speech-to-text and text-to-speech are the phone's own (free, no extra API); only the answer
// uses Gemini, and every answer counts towards the 20-a-day limit.
// ---------------------------------------------------------------------------------------------

enum class VoicePhase { IDLE, LISTENING, THINKING, SPEAKING }

/** Phone speech recognizer + text-to-speech, wired to callbacks on the main thread. */
class VoiceEngine(
    context: Context,
    private val onHeard: (text: String, final: Boolean) -> Unit,
    private val onListenError: (code: Int) -> Unit,
    private val onSpoken: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val recognizer: SpeechRecognizer? =
        if (SpeechRecognizer.isRecognitionAvailable(context)) SpeechRecognizer.createSpeechRecognizer(context) else null
    private var tts: TextToSpeech? = null

    /** Microphone loudness while listening, 0..1, for the orb animation. */
    var level by mutableFloatStateOf(0f)
        private set

    val canListen get() = recognizer != null

    init {
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                level = 0f
                onHeard(results.firstText(), true)
            }

            override fun onPartialResults(partial: Bundle?) {
                val t = partial.firstText()
                if (t.isNotBlank()) onHeard(t, false)
            }

            override fun onError(error: Int) {
                level = 0f
                onListenError(error)
            }

            override fun onRmsChanged(rmsdB: Float) {
                level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            }

            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val t = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val r = tts?.setLanguage(Locale("hi", "IN"))
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.setLanguage(Locale("en", "IN"))
                }
                tts?.setSpeechRate(1.05f)
            }
        }
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                main.post(onSpoken)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                main.post(onSpoken)
            }
        })
        tts = t
    }

    private fun Bundle?.firstText() =
        this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

    fun listen() {
        tts?.stop()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        recognizer?.cancel()
        recognizer?.startListening(intent)
    }

    fun stopListening() {
        recognizer?.cancel()
        level = 0f
    }

    fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "reply")
    }

    fun stopSpeaking() {
        tts?.stop()
    }

    fun release() {
        recognizer?.destroy()
        tts?.stop()
        tts?.shutdown()
    }
}

/** Strips markdown, links and emoji so the voice doesn't read out symbols. */
internal fun cleanForSpeech(text: String): String =
    text.replace(Regex("https?://\\S+"), "")
        .replace(Regex("[*#_`>|~]"), "")
        .replace(Regex("[\\p{So}\\p{Cs}\\uFE0F\\u200D]"), "")
        .replace(Regex("\\s+"), " ")
        .trim()

/**
 * Full-screen voice conversation. Tap the orb to talk / interrupt; it keeps the conversation
 * going on its own (answer, then listen again) until the user goes quiet or closes it.
 */
@Composable
fun VoiceMode(vm: FeedViewModel, onClose: () -> Unit, onQuotaChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf(VoicePhase.IDLE) }
    var heard by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("") }
    var open by remember { mutableStateOf(true) }
    BackHandler { open = false; onClose() }

    // Callbacks need the latest engine; hold it in a box created once.
    val holder = remember { arrayOfNulls<VoiceEngine>(1) }
    val currentClose by rememberUpdatedState(onClose)

    fun startListening() {
        val engine = holder[0] ?: return
        if (!engine.canListen) {
            hint = "इस फ़ोन में आवाज़ पहचानने की सुविधा नहीं मिली। Google ऐप अपडेट करके देखें।"
            phase = VoicePhase.IDLE
            return
        }
        heard = ""
        hint = ""
        phase = VoicePhase.LISTENING
        engine.listen()
    }

    fun answer(question: String) {
        val engine = holder[0] ?: return
        val history = AssistantChat.messages.toList()
        AssistantChat.messages.add(ChatMsg(true, question))
        if (GeminiQuota.remaining(context) <= 0) {
            reply = "आज के $GEMINI_DAILY_LIMIT सवाल पूरे हो गए। कल फिर बात करते हैं!"
            AssistantChat.messages.add(ChatMsg(false, reply))
            phase = VoicePhase.SPEAKING
            engine.speak(reply)
            return
        }
        phase = VoicePhase.THINKING
        scope.launch {
            val r = askGemini(question, history, vm.feed, voice = true)
            if (!open) return@launch
            if (r != null) {
                GeminiQuota.consume(context)
                onQuotaChanged()
                reply = r
                AssistantChat.messages.add(ChatMsg(false, r))
                phase = VoicePhase.SPEAKING
                engine.speak(cleanForSpeech(r))
            } else {
                reply = if (BuildConfig.GEMINI_API_KEY.isBlank()) "AI सहायक अभी चालू नहीं है।"
                else "माफ़ कीजिए, अभी जवाब नहीं मिल पाया। इंटरनेट देखकर दोबारा पूछिए।"
                phase = VoicePhase.SPEAKING
                engine.speak(reply)
            }
        }
    }

    DisposableEffect(Unit) {
        val engine = VoiceEngine(
            context,
            onHeard = { text, final ->
                heard = text
                if (final) {
                    if (text.isBlank()) {
                        phase = VoicePhase.IDLE
                        hint = "कुछ सुनाई नहीं दिया। गोले को छूकर बोलिए।"
                    } else {
                        answer(text)
                    }
                }
            },
            onListenError = { code ->
                if (phase == VoicePhase.LISTENING) {
                    phase = VoicePhase.IDLE
                    hint = when (code) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                            "कुछ सुनाई नहीं दिया। गोले को छूकर बोलिए।"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "इंटरनेट धीमा है, दोबारा कोशिश करें।"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "माइक की अनुमति चाहिए।"
                        else -> "गोले को छूकर फिर से बोलिए।"
                    }
                }
            },
            onSpoken = {
                // Keep talking: after each answer, listen for the next question.
                if (open && phase == VoicePhase.SPEAKING) startListening()
            },
        )
        holder[0] = engine
        onDispose {
            open = false
            engine.release()
            holder[0] = null
        }
    }

    // Stop the mic and voice when the app goes to the background.
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                holder[0]?.stopListening()
                holder[0]?.stopSpeaking()
                phase = VoicePhase.IDLE
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startListening() else hint = "बोलकर पूछने के लिए माइक की अनुमति दें।"
    }

    fun micGranted() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    // Start listening as soon as voice mode opens.
    LaunchedEffect(Unit) {
        if (micGranted()) startListening() else permission.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun onOrbTap() {
        val engine = holder[0] ?: return
        when (phase) {
            VoicePhase.SPEAKING -> { engine.stopSpeaking(); startListening() }
            VoicePhase.LISTENING -> { engine.stopListening(); phase = VoicePhase.IDLE }
            VoicePhase.THINKING -> Unit
            VoicePhase.IDLE -> if (micGranted()) startListening() else permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // ---- UI ----
    val pulse = rememberInfiniteTransition(label = "pulse")
    val breathe by pulse.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(if (phase == VoicePhase.THINKING) 450 else 1100), RepeatMode.Reverse),
        label = "breathe",
    )
    val voiceLevel = holder[0]?.level ?: 0f
    val orbScale by animateFloatAsState(
        targetValue = when (phase) {
            VoicePhase.LISTENING -> 1f + voiceLevel * 0.35f
            VoicePhase.IDLE -> 1f
            else -> breathe
        },
        label = "orb",
    )
    val orbColors = when (phase) {
        VoicePhase.LISTENING -> listOf(Color(0xFFFFB74D), Color(0xFFE8751A))
        VoicePhase.THINKING -> listOf(Color(0xFFB388FF), Color(0xFF7C4DFF))
        VoicePhase.SPEAKING -> listOf(Color(0xFF80DEEA), Color(0xFF7C4DFF))
        VoicePhase.IDLE -> listOf(Color(0xFF9E9E9E), Color(0xFF616161))
    }
    val status = when (phase) {
        VoicePhase.LISTENING -> "सुन रहा हूँ… बोलिए"
        VoicePhase.THINKING -> "सोच रहा हूँ…"
        VoicePhase.SPEAKING -> "बोल रहा हूँ… (बीच में बोलने के लिए छुएँ)"
        VoicePhase.IDLE -> "बात करने के लिए गोले को छुएँ"
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1A1030), Color(0xFF0B0714))))
            // swallow touches so the chat underneath can't be tapped
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("✨ काशी सहायक", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(
                    "आज बचे: ${GeminiQuota.remaining(context)}/$GEMINI_DAILY_LIMIT",
                    color = Color(0xAAFFFFFF),
                    fontSize = 12.sp,
                )
            }
            Spacer(Modifier.height(16.dp))
            // What the user said
            Text(
                heard.ifBlank { " " },
                color = Color(0xCCFFFFFF),
                fontSize = 17.sp,
                textAlign = TextAlign.Center,
                maxLines = 3,
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .size(170.dp)
                    .scale(orbScale)
                    .clip(CircleShape)
                    .background(Brush.radialGradient(orbColors))
                    .clickable { onOrbTap() },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (phase == VoicePhase.IDLE) "🎙️" else "", fontSize = 44.sp)
            }
            Spacer(Modifier.height(22.dp))
            Text(status, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (hint.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(hint, color = Color(0xFFFFCC80), fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.weight(1f))
            // Gemini's answer, also shown as text
            if (reply.isNotBlank()) {
                Text(
                    reply,
                    color = Color.White,
                    fontSize = 16.sp,
                    lineHeight = 24.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "⌨️ लिखकर पूछें",
                    color = Color.White,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0x33FFFFFF))
                        .clickable { open = false; currentClose() }
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                )
                Text(
                    "✕ बंद करें",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFFD32F2F))
                        .clickable { open = false; currentClose() }
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                )
            }
        }
    }
}
