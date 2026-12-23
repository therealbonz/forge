package dev.forge.commandcenter.ui.components

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceCommandSheet(
    onTranscriptReady: (String) -> Unit,
    onSendTranscript: ((String) -> Unit)? = null,
    onUseSample: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var statusText by remember { mutableStateOf("Initializing microphone…") }
    var liveTranscript by remember { mutableStateOf("") }
    var isListening by remember { mutableStateOf(false) }
    var autoSend by remember { mutableStateOf(false) }
    var rmsLevel by remember { mutableFloatStateOf(0f) }

    val recognizerAvailable = remember { SpeechRecognizer.isRecognitionAvailable(context) }
    val recognizer = remember {
        if (recognizerAvailable) {
            runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        } else {
            null
        }
    }

    fun deliverTranscript(raw: String) {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) {
            statusText = "No speech detected — tap Mic to retry"
            return
        }
        if (autoSend && onSendTranscript != null) {
            onSendTranscript(cleaned)
        } else {
            onTranscriptReady(cleaned)
        }
    }

    val systemVoiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isListening = false
        if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!text.isNullOrBlank()) {
                deliverTranscript(text)
            } else {
                statusText = "No speech captured — try again"
            }
        } else {
            statusText = "Voice input cancelled"
        }
    }

    fun launchSystemRecognizer() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your Forge command…")
        }
        runCatching { systemVoiceLauncher.launch(intent) }
            .onFailure { statusText = "No speech recognition app installed on this device" }
    }

    fun buildListenIntent(): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        }

    fun startSpeech() {
        liveTranscript = ""
        if (recognizer == null) {
            statusText = "Opening system voice recognizer…"
            launchSystemRecognizer()
            return
        }
        runCatching {
            recognizer.cancel()
            recognizer.startListening(buildListenIntent())
            statusText = "Listening… speak your task instruction"
            isListening = true
        }.onFailure {
            isListening = false
            statusText = "Inline mic busy — try System Voice or retry"
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startSpeech()
        } else {
            statusText = "Microphone permission denied — grant it in Settings or use a sample"
        }
    }

    fun requestAndStart() {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            startSpeech()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    DisposableEffect(recognizer) {
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListening = true
                statusText = "Listening… speak your task instruction"
            }

            override fun onBeginningOfSpeech() {
                statusText = "Hearing you…"
            }

            override fun onRmsChanged(rmsdB: Float) {
                // Typical SpeechRecognizer rmsdB spans ~-2..10 dB.
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                rmsLevel = normalized
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                isListening = false
                rmsLevel = 0f
                statusText = "Finalizing transcript…"
            }

            override fun onError(error: Int) {
                isListening = false
                rmsLevel = 0f
                if (liveTranscript.isNotBlank()) {
                    statusText = "Stopped early — tap Use Transcript or retry"
                } else {
                    statusText = speechErrorMessage(error)
                }
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                rmsLevel = 0f
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?: liveTranscript
                if (text.isNotBlank()) {
                    liveTranscript = text
                    deliverTranscript(text)
                } else {
                    statusText = "No speech detected — tap Start Mic to retry"
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                if (!partial.isNullOrBlank()) {
                    liveTranscript = partial
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        onDispose {
            runCatching {
                recognizer?.cancel()
                recognizer?.destroy()
            }
        }
    }

    // Hands-free auto-start when opening the sheet (if mic permission is already granted).
    LaunchedEffect(Unit) {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            startSpeech()
        } else {
            statusText = "Tap Start Mic to allow microphone access and dictate"
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = {
            runCatching { recognizer?.cancel() }
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Voice Instruction",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(
                            alpha = if (isListening) 0.16f + (rmsLevel * 0.22f) else 0.12f
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp)
                )
            }

            if (isListening) {
                RmsWaveform(level = rmsLevel)
            }

            if (liveTranscript.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = liveTranscript,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            if (onSendTranscript != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = !autoSend,
                        onClick = { autoSend = false },
                        label = { Text("Review first") }
                    )
                    FilterChip(
                        selected = autoSend,
                        onClick = { autoSend = true },
                        label = { Text("Auto-send") }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (liveTranscript.isNotBlank() && !isListening) {
                    OutlinedButton(
                        onClick = { deliverTranscript(liveTranscript) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (autoSend) "Send Now" else "Use Text", fontWeight = FontWeight.Medium)
                    }
                } else {
                    OutlinedButton(
                        onClick = onUseSample,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Sample", fontWeight = FontWeight.Medium)
                    }
                }

                Button(
                    onClick = {
                        if (isListening) {
                            runCatching { recognizer?.stopListening() }
                            isListening = false
                            rmsLevel = 0f
                            statusText = "Finalizing transcript…"
                        } else {
                            requestAndStart()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        if (isListening) "Stop" else "Start Mic",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            TextButton(onClick = {
                runCatching { recognizer?.cancel() }
                isListening = false
                launchSystemRecognizer()
            }) {
                Text("Use Android System Voice Dialog", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private fun speechErrorMessage(error: Int): String = when (error) {
    SpeechRecognizer.ERROR_AUDIO -> "Audio recording error — check mic hardware"
    SpeechRecognizer.ERROR_CLIENT -> "Speech recognizer interrupted — tap Start Mic"
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
        "Network error during transcription — retry or use System Voice"
    SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that — tap Start Mic and try again"
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Recognizer busy — wait a moment and retry"
    SpeechRecognizer.ERROR_SERVER -> "Speech service error — try System Voice Dialog"
    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard — tap Start Mic to dictate"
    else -> "Mic unavailable — try System Voice Dialog or a sample prompt"
}

@Composable
private fun RmsWaveform(level: Float) {
    val weights = listOf(0.55f, 0.85f, 1.0f, 0.8f, 0.5f)
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(28.dp)
    ) {
        weights.forEachIndexed { idx, w ->
            val target = (0.2f + level * w).coerceIn(0.2f, 1f)
            val animated by animateFloatAsState(
                targetValue = target,
                animationSpec = tween(durationMillis = 120),
                label = "rms_$idx"
            )
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height((26 * animated).dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}
