package com.theveloper.pixelplay.presentation.components

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.viewmodel.GeminiVoiceUiState
import com.theveloper.pixelplay.presentation.viewmodel.GeminiVoiceViewModel
import java.util.Locale
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

private const val MAX_RECOGNITION_RESULTS = 3
private const val AUTOSTART_DELAY_MS = 250L

/**
 * Voice sheet for the Home Gemini button: records one utterance, interprets it
 * on-device when possible and shows what the app did with it.
 *
 * Recognition prefers the platform's on-device model (Pixel / Android 12+), so
 * the common commands need neither a network round trip nor a Gemini key. The
 * on-device engine is biased with the titles and artists already in the
 * library, which keeps names like "chammak challo" from being mistranscribed.
 * Speech handling lives here rather than in the view model so the recognizer
 * follows the composable lifecycle; interpretation lives in
 * [GeminiVoiceViewModel].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeminiVoiceSheet(
    onDismissRequest: () -> Unit,
    viewModel: GeminiVoiceViewModel,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val recognitionHints by viewModel.recognitionHints.collectAsStateWithLifecycle()

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED,
        )
    }
    var isListening by remember { mutableStateOf(false) }
    var partialText by remember { mutableStateOf("") }
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var showCapabilities by remember { mutableStateOf(false) }

    fun stopListening() {
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        isListening = false
    }

    fun startListening(useOnDevice: Boolean = isOnDeviceRecognitionAvailable(context)) {
        if (!hasPermission) return
        if (!SpeechRecognizer.isRecognitionAvailable(context) && !useOnDevice) {
            viewModel.onListeningError("Speech recognition is not available on this device.")
            return
        }
        partialText = ""
        viewModel.onListeningStarted()

        // Android's on-device recognizer is the fast path. If its language pack
        // is missing the error callback below retries once with the regular
        // recognizer instead of failing the request.
        val onDeviceRecognizer = if (useOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull()
        } else {
            null
        }
        val instance = onDeviceRecognizer ?: SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = instance
        instance.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit

                override fun onPartialResults(partialResults: Bundle?) {
                    allFrom(partialResults).firstOrNull()?.let { partialText = it }
                }

                override fun onResults(results: Bundle?) {
                    val transcripts = allFrom(results).ifEmpty {
                        listOfNotNull(partialText.trim().takeIf { it.isNotEmpty() })
                    }
                    stopListening()
                    if (transcripts.isEmpty()) {
                        viewModel.onListeningError("I didn't catch that. Try again.")
                    } else {
                        viewModel.submit(transcripts.first(), transcripts.drop(1))
                    }
                }

                override fun onError(error: Int) {
                    if (useOnDevice && error in ON_DEVICE_FALLBACK_ERRORS) {
                        stopListening()
                        partialText = ""
                        startListening(useOnDevice = false)
                        return
                    }
                    stopListening()
                    viewModel.onListeningError(
                        when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH,
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                            -> "I didn't catch that. Try again."
                            SpeechRecognizer.ERROR_AUDIO -> "Microphone is busy. Try again."
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                                "Microphone permission is required to listen."
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                "Speech service is unreachable. Check your connection."
                            else -> "Speech recognition failed. Try again."
                        },
                    )
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            },
        )
        instance.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, MAX_RECOGNITION_RESULTS)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                if (useOnDevice) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && recognitionHints.isNotEmpty()) {
                    putStringArrayListExtra(
                        RecognizerIntent.EXTRA_BIASING_STRINGS,
                        ArrayList(recognitionHints),
                    )
                }
            },
        )
        isListening = true
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
        if (granted) {
            startListening()
        } else {
            viewModel.onListeningError("Microphone permission is required to listen.")
        }
    }

    fun requestAndStart() {
        if (hasPermission) {
            startListening()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    DisposableEffect(Unit) {
        onDispose { stopListening() }
    }

    ModalBottomSheet(
        onDismissRequest = {
            stopListening()
            viewModel.reset()
            onDismissRequest()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        LaunchedEffect(Unit) {
            viewModel.prepareRecognition()
            kotlinx.coroutines.delay(AUTOSTART_DELAY_MS)
            if (state is GeminiVoiceUiState.Idle) requestAndStart()
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_gemini_spark),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(32.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.gemini_voice_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                IconButton(
                    onClick = { showCapabilities = true },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = stringResource(R.string.gemini_voice_capabilities_open),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            VoiceStateIndicator(
                state = state,
                isListening = isListening,
                partialText = partialText,
            )

            VoicePrimaryAction(
                state = state,
                isListening = isListening,
                onMicClick = {
                    if (isListening) {
                        stopListening()
                        viewModel.onListeningStopped()
                    } else {
                        requestAndStart()
                    }
                },
                onRetry = { viewModel.reset() },
                onDismiss = {
                    stopListening()
                    viewModel.reset()
                    onDismissRequest()
                },
            )
        }
    }

    if (showCapabilities) {
        VoiceCapabilitiesDialog(onDismiss = { showCapabilities = false })
    }
}

/**
 * Compact "what can I say" popover. Deliberately short labels with icons so the
 * listening screen stays uncluttered.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceCapabilitiesDialog(onDismiss: () -> Unit) {
    BasicAlertDialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 360.dp),
            shape = AbsoluteSmoothCornerShape(28.dp, 60),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.gemini_voice_capabilities_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.gemini_voice_close),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                VoiceCapabilityRow(
                    icon = Icons.Rounded.MusicNote,
                    label = R.string.gemini_voice_capability_play,
                )
                VoiceCapabilityRow(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    label = R.string.gemini_voice_capability_queue,
                )
                VoiceCapabilityRow(
                    icon = Icons.Rounded.SkipNext,
                    label = R.string.gemini_voice_capability_controls,
                )
                VoiceCapabilityRow(
                    icon = Icons.Rounded.Shuffle,
                    label = R.string.gemini_voice_capability_shuffle,
                )
                VoiceCapabilityRow(
                    icon = Icons.Rounded.FavoriteBorder,
                    label = R.string.gemini_voice_capability_like,
                )
                VoiceCapabilityRow(
                    icon = Icons.Rounded.AutoAwesome,
                    label = R.string.gemini_voice_capability_general,
                )
            }
        }
    }
}

@Composable
private fun VoiceCapabilityRow(
    icon: ImageVector,
    @StringRes label: Int,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Box(
                modifier = Modifier.size(30.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VoiceStateIndicator(
    state: GeminiVoiceUiState,
    isListening: Boolean,
    partialText: String,
) {
    val transition = rememberInfiniteTransition(label = "mic_pulse")
    val scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = if (isListening) 1.12f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(700),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "mic_pulse_scale",
    )

    Box(
        modifier = Modifier
            .size(96.dp)
            .scale(scale)
            .background(
                brush = Brush.radialGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                        Color.Transparent,
                    ),
                ),
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            state is GeminiVoiceUiState.Thinking || state is GeminiVoiceUiState.Ready -> LoadingIndicator(
                modifier = Modifier.size(40.dp),
                color = MaterialTheme.colorScheme.primary,
            )
            state is GeminiVoiceUiState.Done -> Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp),
            )
            state is GeminiVoiceUiState.Error -> Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(48.dp),
            )
            else -> Icon(
                painter = painterResource(R.drawable.ic_gemini_spark),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(44.dp),
            )
        }
    }

    val message = when (state) {
        GeminiVoiceUiState.Idle -> stringResource(R.string.gemini_voice_hint)
        GeminiVoiceUiState.Listening ->
            partialText.ifBlank { stringResource(R.string.gemini_voice_listening) }
        is GeminiVoiceUiState.Thinking -> state.transcript
        is GeminiVoiceUiState.Ready -> state.transcript
        is GeminiVoiceUiState.Done -> state.message
        is GeminiVoiceUiState.Error -> state.message
    }

    Text(
        text = message,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun VoicePrimaryAction(
    state: GeminiVoiceUiState,
    isListening: Boolean,
    onMicClick: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    when {
        state is GeminiVoiceUiState.Done || state is GeminiVoiceUiState.Error -> {
            Button(onClick = onRetry) {
                Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    text = stringResource(R.string.gemini_voice_talk_again),
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.gemini_voice_close))
            }
        }

        else -> {
            IconButton(
                onClick = onMicClick,
                modifier = Modifier
                    .size(64.dp)
                    .background(
                        color = if (isListening) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        shape = CircleShape,
                    ),
            ) {
                Icon(
                    imageVector = if (isListening) Icons.Rounded.MusicNote else Icons.Rounded.Mic,
                    contentDescription = stringResource(
                        if (isListening) R.string.gemini_voice_stop else R.string.gemini_voice_talk,
                    ),
                    tint = if (isListening) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
    }
}

private val ON_DEVICE_FALLBACK_ERRORS: Set<Int> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        setOf(
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
        )
    } else {
        emptySet()
    }

private fun isOnDeviceRecognitionAvailable(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

private fun allFrom(bundle: Bundle?): List<String> =
    bundle
        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        .orEmpty()
