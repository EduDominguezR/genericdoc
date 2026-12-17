package com.genericdoc.app.ui.tutorial

import android.speech.tts.TextToSpeech
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genericdoc.app.R
import com.genericdoc.app.ui.components.SurfaceCard
import com.genericdoc.app.ui.theme.AmberWarning
import com.genericdoc.app.ui.theme.CyanAccent
import com.genericdoc.app.ui.theme.EmeraldSuccess
import com.genericdoc.app.ui.theme.IndigoPrimary
import com.genericdoc.app.ui.theme.VioletAccent
import java.util.Locale

private class TutorialTtsState(
    val ttsReady: Boolean,
    val hasOfflineVoice: Boolean,
    val speak: (String, String) -> Unit,
    val stop: () -> Unit
)

@Composable
private fun rememberTutorialTtsState(): TutorialTtsState {
    val context = LocalContext.current
    var ttsReady by remember { mutableStateOf(false) }
    var hasOfflineVoice by remember { mutableStateOf(false) }
    var ttsInstance by remember { mutableStateOf<TextToSpeech?>(null) }

    DisposableEffect(context) {
        val locale = Locale.getDefault()
        var localTts: TextToSpeech? = null
        runCatching {
            localTts = TextToSpeech(context) { status ->
                val engine = localTts ?: return@TextToSpeech
                if (status == TextToSpeech.SUCCESS) {
                    val langStatus = runCatching { engine.setLanguage(locale) }
                        .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                    val descriptors = TutorialLogic.extractVoiceDescriptors(engine)
                    val voiceAvailable = if (descriptors.isNotEmpty()) {
                        TutorialLogic.hasOfflineVoiceDescriptor(descriptors, locale.language)
                    } else {
                        langStatus >= TextToSpeech.LANG_AVAILABLE
                    }
                    ttsReady = true
                    hasOfflineVoice = voiceAvailable
                } else {
                    ttsReady = false
                    hasOfflineVoice = false
                }
            }
            ttsInstance = localTts
        }
        onDispose {
            runCatching { localTts?.stop(); localTts?.shutdown() }
        }
    }

    return remember(ttsReady, hasOfflineVoice, ttsInstance) {
        TutorialTtsState(
            ttsReady = ttsReady,
            hasOfflineVoice = hasOfflineVoice,
            speak = { text, id -> runCatching { ttsInstance?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) } },
            stop = { runCatching { ttsInstance?.stop() } }
        )
    }
}

@Composable
fun TutorialScreen(
    onSkipOrFinish: () -> Unit,
    onPracticeSample: () -> Unit
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val tts = rememberTutorialTtsState()

    BackHandler {
        tts.stop()
        if (step > 0) step -= 1 else onSkipOrFinish()
    }

    val (stepTitle, stepBody, illustrationCd) = resolveStepCopy(step)

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 600.dp).fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                TutorialTopHeader(step = step, onSkip = { tts.stop(); onSkipOrFinish() })
                if (step in 1..4) TutorialStepDots(currentStep = step)

                TutorialStepContent(
                    step = step,
                    stepTitle = stepTitle,
                    stepBody = stepBody,
                    illustrationCd = illustrationCd,
                    showListenButton = step in 1..4 && TutorialLogic.shouldShowListenButton(tts.ttsReady, tts.hasOfflineVoice),
                    onListen = { tts.speak("$stepTitle. $stepBody", "step_$step") },
                    modifier = Modifier.weight(1f)
                )

                Spacer(Modifier.height(12.dp))
                TutorialBottomActions(
                    step = step,
                    onStart = { step = 1 },
                    onBack = { tts.stop(); step -= 1 },
                    onNext = { tts.stop(); step += 1 },
                    onSkipOrFinish = { tts.stop(); onSkipOrFinish() },
                    onPracticeSample = { tts.stop(); onPracticeSample() }
                )
            }
        }
    }
}

@Composable
private fun resolveStepCopy(step: Int): Triple<String, String, String> {
    val title = when (step) {
        1 -> stringResource(R.string.tutorial_step1_title)
        2 -> stringResource(R.string.tutorial_step2_title)
        3 -> stringResource(R.string.tutorial_step3_title)
        4 -> stringResource(R.string.tutorial_step4_title)
        else -> stringResource(R.string.tutorial_welcome_title)
    }
    val body = when (step) {
        1 -> stringResource(R.string.tutorial_step1_body)
        2 -> stringResource(R.string.tutorial_step2_body)
        3 -> stringResource(R.string.tutorial_step3_body)
        4 -> stringResource(R.string.tutorial_step4_body)
        else -> stringResource(R.string.tutorial_welcome_subtitle)
    }
    val cd = when (step) {
        1 -> stringResource(R.string.cd_tutorial_step1)
        2 -> stringResource(R.string.cd_tutorial_step2)
        3 -> stringResource(R.string.cd_tutorial_step3)
        4 -> stringResource(R.string.cd_tutorial_step4)
        else -> stringResource(R.string.cd_scanner_badge)
    }
    return Triple(title, body, cd)
}

@Composable
private fun TutorialTopHeader(step: Int, onSkip: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (step in 1..4) {
            val counterText = stringResource(R.string.tutorial_step_counter, step)
            Text(
                text = counterText,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = counterText
                }
            )
        } else {
            Spacer(Modifier.width(1.dp))
        }
        TextButton(
            onClick = onSkip,
            modifier = Modifier.heightIn(min = 56.dp).minimumInteractiveComponentSize().testTag("tutorial_skip_button")
        ) {
            Text(stringResource(R.string.tutorial_skip), fontSize = 18.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun TutorialStepDots(currentStep: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (idx in 1..4) {
            val active = idx == currentStep
            Surface(
                shape = CircleShape,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                modifier = Modifier.padding(horizontal = 6.dp).size(if (active) 16.dp else 12.dp)
            ) {}
        }
    }
}

@Composable
private fun TutorialStepContent(
    step: Int,
    stepTitle: String,
    stepBody: String,
    illustrationCd: String,
    showListenButton: Boolean,
    onListen: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        SurfaceCard(
            cornerRadius = 26.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .padding(16.dp)
                    .semantics { contentDescription = illustrationCd },
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = step,
                    transitionSpec = {
                        fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) togetherWith
                            fadeOut(spring(stiffness = Spring.StiffnessMediumLow))
                    },
                    label = "tutorial_step_anim"
                ) { targetStep ->
                    TutorialVectorIllustration(step = targetStep)
                }
            }
        }

        Text(
            text = stepTitle,
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.fillMaxWidth().semantics { heading() }
        )
        Text(
            text = stepBody,
            fontSize = 21.sp,
            lineHeight = 29.sp,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.fillMaxWidth()
        )

        if (showListenButton) {
            OutlinedButton(
                onClick = onListen,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("tutorial_listen_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.tutorial_listen_step), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun TutorialBottomActions(
    step: Int,
    onStart: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onSkipOrFinish: () -> Unit,
    onPracticeSample: () -> Unit
) {
    when (step) {
        0 -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TutorialPrimaryButton(text = stringResource(R.string.tutorial_start), onClick = onStart, modifier = Modifier.testTag("tutorial_start_button"))
            OutlinedButton(onClick = onSkipOrFinish, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("tutorial_not_now_button")) {
                Text(stringResource(R.string.tutorial_not_now), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        in 1..3 -> Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f).heightIn(min = 58.dp).testTag("tutorial_back_button")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.tutorial_back), fontSize = 18.sp)
            }
            Box(modifier = Modifier.weight(1f)) {
                TutorialPrimaryButton(text = stringResource(R.string.tutorial_next), icon = Icons.AutoMirrored.Rounded.ArrowForward, onClick = onNext, modifier = Modifier.testTag("tutorial_next_button"))
            }
        }
        else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TutorialPrimaryButton(text = stringResource(R.string.tutorial_practice_sample), icon = Icons.Rounded.Description, onClick = onPracticeSample, modifier = Modifier.testTag("tutorial_practice_button"))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.tutorial_back), fontSize = 18.sp)
                }
                OutlinedButton(onClick = onSkipOrFinish, modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("tutorial_finish_button")) {
                    Icon(Icons.Rounded.Check, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.tutorial_finish), fontSize = 18.sp)
                }
            }
        }
    }
}

@Composable
private fun TutorialPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    val shape = RoundedCornerShape(18.dp)
    Button(
        onClick = onClick,
        shape = shape,
        colors = ButtonDefaults.buttonColors(containerColor = IndigoPrimary, contentColor = Color.White),
        modifier = modifier.fillMaxWidth().heightIn(min = 58.dp).clip(shape)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun TutorialVectorIllustration(step: Int) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        when (step) {
            0 -> drawWelcomeIllustration()
            1 -> drawLightingIllustration()
            2 -> drawFrameIllustration()
            3 -> drawCropIllustration()
            else -> drawSavedPdfIllustration()
        }
    }
}

private fun DrawScope.drawWelcomeIllustration() {
    val w = size.width
    val h = size.height
    drawRoundRect(color = Color(0xFF1E2235), topLeft = Offset(w * 0.24f, h * 0.1f), size = Size(w * 0.52f, h * 0.8f), cornerRadius = CornerRadius(24f, 24f))
    drawRoundRect(color = Color.White, topLeft = Offset(w * 0.3f, h * 0.16f), size = Size(w * 0.4f, h * 0.68f), cornerRadius = CornerRadius(14f, 14f))
    for (i in 0..3) {
        val y = h * (0.28f + i * 0.11f)
        drawLine(color = Color(0xFFCBD5E1), start = Offset(w * 0.35f, y), end = Offset(w * 0.64f, y), strokeWidth = 7f, cap = StrokeCap.Round)
    }
    drawRoundRect(brush = Brush.horizontalGradient(listOf(IndigoPrimary, VioletAccent)), topLeft = Offset(w * 0.28f, h * 0.48f), size = Size(w * 0.44f, 10f), cornerRadius = CornerRadius(6f, 6f))
}

private fun DrawScope.drawLightingIllustration() {
    val w = size.width
    val h = size.height
    drawRoundRect(color = Color(0xFF262938), topLeft = Offset(w * 0.08f, h * 0.32f), size = Size(w * 0.84f, h * 0.58f), cornerRadius = CornerRadius(24f, 24f))
    drawRoundRect(color = Color.White, topLeft = Offset(w * 0.26f, h * 0.40f), size = Size(w * 0.48f, h * 0.42f), cornerRadius = CornerRadius(12f, 12f))
    drawCircle(color = AmberWarning, radius = 22f, center = Offset(w * 0.5f, h * 0.14f))
    for (dx in listOf(-0.12f, 0f, 0.12f)) {
        drawLine(color = AmberWarning.copy(alpha = 0.7f), start = Offset(w * 0.5f, h * 0.22f), end = Offset(w * (0.5f + dx), h * 0.36f), strokeWidth = 5f, cap = StrokeCap.Round)
    }
}

private fun DrawScope.drawFrameIllustration() {
    val w = size.width
    val h = size.height
    drawRoundRect(color = Color(0xFF1C2033), topLeft = Offset(w * 0.28f, h * 0.06f), size = Size(w * 0.44f, h * 0.88f), cornerRadius = CornerRadius(28f, 28f))
    drawRoundRect(color = Color.White, topLeft = Offset(w * 0.34f, h * 0.16f), size = Size(w * 0.32f, h * 0.44f), cornerRadius = CornerRadius(10f, 10f))
    drawRoundRect(color = VioletAccent, topLeft = Offset(w * 0.33f, h * 0.15f), size = Size(w * 0.34f, h * 0.46f), cornerRadius = CornerRadius(12f, 12f), style = Stroke(width = 7f))
    drawCircle(brush = Brush.linearGradient(listOf(IndigoPrimary, VioletAccent)), radius = 24f, center = Offset(w * 0.5f, h * 0.78f))
}

private fun DrawScope.drawCropIllustration() {
    val w = size.width
    val h = size.height
    drawRoundRect(color = Color(0xFF1F2437), topLeft = Offset(w * 0.18f, h * 0.08f), size = Size(w * 0.64f, h * 0.84f), cornerRadius = CornerRadius(22f, 22f))
    val tl = Offset(w * 0.30f, h * 0.20f)
    val tr = Offset(w * 0.70f, h * 0.18f)
    val br = Offset(w * 0.72f, h * 0.78f)
    val bl = Offset(w * 0.28f, h * 0.76f)
    val path = Path().apply { moveTo(tl.x, tl.y); lineTo(tr.x, tr.y); lineTo(br.x, br.y); lineTo(bl.x, bl.y); close() }
    drawPath(path, color = Color.White.copy(alpha = 0.92f))
    drawPath(path, color = CyanAccent, style = Stroke(width = 6f))
    listOf(tl, tr, br, bl).forEach { corner ->
        drawCircle(color = Color.White, radius = 16f, center = corner)
        drawCircle(color = IndigoPrimary, radius = 11f, center = corner)
    }
}

private fun DrawScope.drawSavedPdfIllustration() {
    val w = size.width
    val h = size.height
    drawRoundRect(color = Color.White, topLeft = Offset(w * 0.22f, h * 0.14f), size = Size(w * 0.42f, h * 0.72f), cornerRadius = CornerRadius(18f, 18f))
    drawRoundRect(color = IndigoPrimary.copy(alpha = 0.14f), topLeft = Offset(w * 0.22f, h * 0.14f), size = Size(w * 0.42f, h * 0.72f), cornerRadius = CornerRadius(18f, 18f), style = Stroke(width = 5f))
    drawCircle(color = EmeraldSuccess, radius = 28f, center = Offset(w * 0.70f, h * 0.34f))
    drawLine(color = Color.White, start = Offset(w * 0.67f, h * 0.34f), end = Offset(w * 0.695f, h * 0.38f), strokeWidth = 6f, cap = StrokeCap.Round)
    drawLine(color = Color.White, start = Offset(w * 0.695f, h * 0.38f), end = Offset(w * 0.74f, h * 0.30f), strokeWidth = 6f, cap = StrokeCap.Round)
    drawRoundRect(brush = Brush.horizontalGradient(listOf(IndigoPrimary, VioletAccent)), topLeft = Offset(w * 0.56f, h * 0.62f), size = Size(w * 0.24f, h * 0.18f), cornerRadius = CornerRadius(24f, 24f))
}
