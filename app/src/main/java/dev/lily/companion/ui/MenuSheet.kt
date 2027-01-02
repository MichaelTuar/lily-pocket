package dev.lily.companion.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.lily.companion.data.PersonaExamples

/** The moods a hand can pick, in display order. Mirrors what app.js can wear. */
private val MOOD_CHOICES = listOf(
    "neutral" to "Neutral",
    "happy" to "Happy",
    "relaxed" to "Relaxed",
    "sad" to "Sad",
    "angry" to "Angry",
    "surprised" to "Surprised",
)

/** The phone's pose subset, ported from the desktop rig: six of them. */
private val POSE_CHOICES = listOf(
    "stand" to "Stand",
    "sit" to "Sit",
    "think" to "Think",
    "lounge" to "Lounge",
    "seiza" to "Seiza",
    "casuallean" to "Casual Lean",
)

/**
 * The phone's "right-click menu": a bottom sheet with the clear categories.
 *
 * Built as a custom overlay (dimmed scrim + sliding panel) rather than the experimental
 * Material3 bottom-sheet API, so it behaves the same on every version. Tap the dim area
 * or "Done" to close; taps inside the panel are absorbed so they never dismiss it.
 * Mood (wear a face), Pose (stand / sit / think / lounge + orbiting), Voice (which
 * clip the PC speaks with), Model + Avatar (which persona, which face), Background
 * (your photo or GIF), Settings (speak on/off, tone-matching, clear history).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LilyMenuSheet(
    showSheet: Boolean,
    mood: String,
    onMood: (String) -> Unit,
    selectedPose: String,
    onPose: (String) -> Unit,
    orbiting: Boolean,
    onOrbiting: (Boolean) -> Unit,
    freeWill: Boolean,
    onFreeWill: (Boolean) -> Unit,
    fpsCap: Int,
    onFpsCap: (Int) -> Unit,
    personaPrompt: String,
    onPersonaPrompt: (String) -> Unit,
    roleplayActions: Boolean,
    onRoleplayActions: (Boolean) -> Unit,
    personaTemp: Float,
    onPersonaTemp: (Float) -> Unit,
    onPersonaTempFinished: () -> Unit,
    personaCtx: Int,
    onPersonaCtx: (Int) -> Unit,
    personaExample: String,
    personaBusy: Boolean,
    personaStatus: String?,
    onSavePersona: () -> Unit,
    attachEnabled: Boolean,
    onAttachEnabled: (Boolean) -> Unit,
    micMode: String,
    onMicMode: (String) -> Unit,
    sendNow: Boolean,
    onSendNow: (Boolean) -> Unit,
    userVibe0: Float,
    userVibe1: Float,
    activeChip: String,
    onPresetSelect: (String, Float) -> Unit,
    onVibeApply: (Int, Float) -> Unit,
    onVibeSave: (Int) -> Unit,
    clipboardCount: Int,
    onOpenClipboard: () -> Unit,
    voices: List<Pair<String, String>>,
    selectedVoice: String?,
    onVoice: (String) -> Unit,
    models: List<String>,
    selectedModel: String,
    onModel: (String) -> Unit,
    avatars: List<String>,
    selectedAvatar: String,
    avatarBusy: Boolean,
    onAvatar: (String) -> Unit,
    backgroundSet: Boolean,
    onPickBackground: () -> Unit,
    onClearBackground: () -> Unit,
    lightScale: Float,
    onLightScale: (Float) -> Unit,
    onClearChat: () -> Unit,
    docked: Boolean,
    onDocked: (Boolean) -> Unit,
    onChangePairing: () -> Unit,
    speakReplies: Boolean,
    onSpeakReplies: (Boolean) -> Unit,
    moodAuto: Boolean,
    onMoodAuto: (Boolean) -> Unit,
    focusActive: Boolean,
    onFocusToggle: (Boolean) -> Unit,
    soul: Boolean,
    onSoul: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    // Example picker (Settings -> Prompt -> Load example). Local UI state only:
    // choosing an example fills the prompt box as a draft; it never saves by itself.
    var examplesOpen by remember { mutableStateOf(false) }
    LaunchedEffect(showSheet) { if (!showSheet) examplesOpen = false }

    AnimatedVisibility(
        visible = showSheet,
        enter = fadeIn() + slideInVertically { it / 4 },
        exit = fadeOut() + slideOutVertically { it / 4 },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable { onDismiss() },
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.colorScheme.surface,
                        RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    )
                    // Absorb taps on the panel so they never fall through to the scrim.
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {}
                    .navigationBarsPadding()
                    .padding(bottom = 6.dp),
            ) {
                // Bound the scrollable area to ~82% of the screen so every option —
                // including the Settings at the very bottom — is reachable by scrolling.
                val maxScroll = (LocalConfiguration.current.screenHeightDp * 0.82f).dp
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxScroll)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Lily",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onDismiss) { Text("Done") }
                    }
                    Spacer(Modifier.height(10.dp))

                    SectionLabel("Mood")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MOOD_CHOICES.forEach { (key, label) ->
                            MoodChip(label, selected = key == mood) { onMood(key) }
                        }
                    }
                    Text(
                        text = "They also read your tone automatically — this sets their face by hand.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Spacer(Modifier.height(20.dp))

                    SectionLabel("Pose")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        POSE_CHOICES.forEach { (key, label) ->
                            MoodChip(label, selected = key == selectedPose && !freeWill) { onPose(key) }
                        }
                        MoodChip("Free Will", selected = freeWill) { onFreeWill(!freeWill) }
                    }
                    Text(
                        text = if (freeWill) {
                            "They pick their own poses on a lazy schedule — choosing any pose takes the wheel back."
                        } else {
                            "They settle into each pose like a person — no darting. Free Will lets them drift."
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    SettingToggle("Orbiting (drag to turn them)", orbiting, onOrbiting)
                    Text(
                        text = "On: drag their body to spin around, drag their face to turn their head. Off: they stay put.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(20.dp))

                    SectionLabel("Mode")
                    SettingToggle("Focus session (25 min)", focusActive) { onFocusToggle(it) }
                    Text(
                        text = "They call the start and the break out loud.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SettingToggle("Their own thoughts", soul) { onSoul(it) }
                    Text(
                        text = "Now and then they share a thought genuinely on their mind, or follow up on something you told them — like a companion thinking aloud beside you. They never fill space for the sake of it; the quiet between you is comfortable, not empty.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(20.dp))

                    SectionLabel("Clipboard")
                    TextButton(onClick = onOpenClipboard) {
                        Text(
                            text = if (clipboardCount > 0) "Open the remind-me clipboard ($clipboardCount note${if (clipboardCount == 1) "" else "s"})"
                            else "Open the remind-me clipboard",
                            fontSize = 13.sp,
                        )
                    }
                    Text(
                        text = "Notes you asked them to remember — they read this when you ask what's on today's agenda, and add to it when you say \"remind me about…\". Stored on your PC, never logged.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(20.dp))

                    SectionLabel("Voice")
                    if (voices.isEmpty()) {
                        Text(
                            text = "No voices found on the PC yet.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        voices.forEach { (id, name) ->
                            VoiceRow(name, selected = id == selectedVoice) { onVoice(id) }
                        }
                    }
                    Text(
                        text = "Mic button",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MoodChip("Tap to speak", selected = micMode == "tap") { onMicMode("tap") }
                        MoodChip("Hold to speak", selected = micMode == "hold") { onMicMode("hold") }
                    }
                    Text(
                        text = "Tap: one tap starts recording, one tap stops. Hold: press and hold while you speak, walkie-talkie style.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SettingToggle("Send immediately", sendNow, onSendNow)
                    Text(
                        text = "When on, what the mic hears goes straight to them the moment you finish. When off, it lands in the message box so you can edit first.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(20.dp))

                    SectionLabel("Model")
                    if (models.isEmpty()) {
                        Text(
                            text = "No models found on the PC yet.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        models.forEach { name ->
                            VoiceRow(name, selected = name == selectedModel) { onModel(name) }
                        }
                    }
                    Text(
                        text = "Which persona the phone talks to — like the desktop's model picker.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(20.dp))

                    SectionLabel("Avatar")
                    VoiceRow("Bundled — Lily", selected = selectedAvatar.isEmpty()) { onAvatar("") }
                    if (avatars.isEmpty()) {
                        Text(
                            text = "No VRM models found on the PC yet.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        avatars.forEach { name ->
                            VoiceRow(name, selected = name == selectedAvatar) { onAvatar(name) }
                        }
                    }
                    if (avatarBusy) {
                        Text(
                            text = "Downloading…",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        text = "Their face — from the PC's avatars folder, downloaded to this phone. Bundled Lily stays the fallback.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(20.dp))

                    SectionLabel("Background")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (backgroundSet) "Your photo / GIF" else "Default gradient",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onPickBackground) { Text("Choose…") }
                        if (backgroundSet) {
                            TextButton(onClick = onClearBackground) {
                                Text("Remove", color = Color(0xFFDD6B5F))
                            }
                        }
                    }
                    Text(
                        text = "Animated GIFs work — the page loops them natively. A dark wash keeps everything readable.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(20.dp))

                    SectionLabel("Settings")
                    // --- Prompt: her personality, typed not compiled ---------------
                    // One file on the PC (data/persona.json) that BOTH apps honor:
                    // the chat window through the backend, the pet window through
                    // llama.js. Empty box = her built-in persona answers, unchanged.
                    Text(
                        text = "Prompt",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    OutlinedTextField(
                        value = personaPrompt,
                        onValueChange = onPersonaPrompt,
                        placeholder = { Text("Who are they? Write their personality here…") },
                        minLines = 3,
                        maxLines = 6,
                        enabled = !personaBusy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = { examplesOpen = true },
                            enabled = !personaBusy,
                        ) {
                            Text("Load example")
                        }
                        TextButton(onClick = onSavePersona, enabled = !personaBusy) {
                            Text(if (personaBusy) "Saving…" else "Save")
                        }
                        personaStatus?.let {
                            Text(
                                text = it,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        text = "Load example opens a picker of ready-made personalities to try (plus Surprise me for a random one). Picking one fills the box as a draft - edit it freely, then tap Save to make it yours on the PC.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SettingToggle("Let character use *actions* on their own", roleplayActions, onRoleplayActions)
                    Text(
                        text = "Off by default: your character only uses *actions* (like *high fives you back*) when you start them. On: they may add small *action* beats like *stretches out on the couch* whenever it fits.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Imagination",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Steady", fontSize = 12.sp)
                        Slider(
                            value = personaTemp,
                            onValueChange = onPersonaTemp,
                            onValueChangeFinished = onPersonaTempFinished,
                            // The human band: 7 detents, 0.2 apart (0.2 grounded ↔ 1.4
                            // adventurous). Below 0.2 she turns robotic, above 1.4
                            // incoherent — the old 0–2 extremes were bar length, not settings.
                            valueRange = 0.2f..1.4f,
                            steps = 6,
                            modifier = Modifier.weight(1f),
                        )
                        Text("Dreamy", fontSize = 12.sp)
                    }
                    Text(
                        text = "What this slider changes is how freely they word things. Steady: ask the same question twice and they answer the same calm, precise way every time — reliable for studying and facts. Dreamy: they take more risks — unexpected words, metaphors, playful tangents — more colorful, less consistent, and they might wander a bit off-topic. Not sure? Cozy & Grounded is the tested sweet spot.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Memory span",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MoodChip("Quick", selected = personaCtx == 2048) { onPersonaCtx(2048) }
                        MoodChip("Normal", selected = personaCtx == 4096) { onPersonaCtx(4096) }
                        MoodChip("Long", selected = personaCtx == 8192) { onPersonaCtx(8192) }
                    }
                    Text(
                        text = "How much conversation they hold in mind at once. Long remembers more; it also uses more memory on the PC.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Style presets",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MoodChip("Direct", selected = activeChip == "Direct") { onPresetSelect("Direct", 0.2f) }
                        MoodChip("Focused & calm", selected = activeChip == "Focused & calm") { onPresetSelect("Focused & calm", 0.4f) }
                        MoodChip("Cozy & grounded", selected = activeChip == "Cozy & grounded") { onPresetSelect("Cozy & grounded", 0.8f) }
                        MoodChip("Playful", selected = activeChip == "Playful") { onPresetSelect("Playful", 1.0f) }
                        MoodChip("Dreaming aloud", selected = activeChip == "Dreaming aloud") { onPresetSelect("Dreaming aloud", 1.2f) }
                        UserVibeChip("Vibe 1", filled = userVibe0 > 0f, selected = activeChip == "v0",
                            onApply = { onVibeApply(0, userVibe0) }, onSave = { onVibeSave(0) })
                        UserVibeChip("Vibe 2", filled = userVibe1 > 0f, selected = activeChip == "v1",
                            onApply = { onVibeApply(1, userVibe1) }, onSave = { onVibeSave(1) })
                    }
                    Text(
                        text = "Tap a preset or vibe to feel it - it saves to your PC right away and stays lit after a restart, only one at a time. Tap an empty Vibe slot to save your current setting there; tap a saved one to return; long-press overwrites. Dragging the slider = your own mix (it saves when you let go; nothing lit). Their words stay yours; presets only change how freely they wander.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Their personality lives in a file on your PC — both apps read the same one, so they are this person everywhere. Leave it empty and the model's built-in voice answers. Never logged, never uploaded.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(20.dp))
                    SettingToggle("Speak replies aloud", speakReplies, onSpeakReplies)
                    SettingToggle("Match their face to your tone", moodAuto, onMoodAuto)
                    SettingToggle("Attach files to messages", attachEnabled, onAttachEnabled)
                    SettingToggle("Docked mode (USB cable)", docked, onDocked)
                    Text(
                        text = "No Wi-Fi or cellular data needed. Plug your phone into your PC/laptop with a USB cable and turn this on — Lily opens your phone's USB-tethering screen for you (Android doesn't let apps flip it themselves, so that one tap is yours). Flip USB tethering on, come back, and she connects over the cable: blue light · Docked. Your phone charges while docked; unplugging drops the blue light at once and falls back to Wi-Fi/WireGuard on her own. Docked mode stays on so she re-docks automatically next time you plug in.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Turns the \"+\" button beside the message box on or off — docs, PDFs and photos ride to the PC with your message. File contents never touch the logs.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Lighting",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("🌑", fontSize = 12.sp)
                        Slider(
                            value = lightScale,
                            onValueChange = onLightScale,
                            valueRange = 0.3f..1.3f,
                            steps = 19,
                            modifier = Modifier.weight(1f),
                        )
                        Text("☀️", fontSize = 12.sp)
                    }
                    Text(
                        text = "Dimmer keeps their face inside a moody background; brighter suits the plain gradient.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(20.dp))
                    SectionLabel("Performance")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MoodChip("30 fps", selected = fpsCap == 30) { onFpsCap(30) }
                        MoodChip("60 fps", selected = fpsCap == 60) { onFpsCap(60) }
                        MoodChip("Full", selected = fpsCap == 0) { onFpsCap(0) }
                    }
                    Text(
                        text = "Capping frames halves the GPU work on weaker phones — their idle motion is slow, so 30 fps still reads smooth. Full = your display's own rate.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(20.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Connection",
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Change the PC address, pairing token or certificate.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = onChangePairing) {
                            Text("Pairing…")
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Clear conversation history",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onClearChat) {
                            Text("Clear", color = Color(0xFFDD6B5F))
                        }
                    }
                    Text(
                        text = "Chat lives on this phone only — never cloud-backed up. Clear wipes it for good.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }

    // Example personas picker: a few creative starters (bundled in the app, so they
    // work even when the PC is unreachable) plus the PC's own built-in example, and
    // "Surprise me" for a random pick that is different from what is in the box.
    // Choosing only fills the draft; the user still edits and taps Save.
    if (examplesOpen && showSheet) {
        val pool = remember(personaExample) { PersonaExamples.pool(personaExample) }
        AlertDialog(
            onDismissRequest = { examplesOpen = false },
            title = { Text("Example personas") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = "Pick a starter to fill the box as a draft, make it yours, then tap Save. Or tap Surprise me for a random one.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    pool.forEach { ex ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            onClick = {
                                onPersonaPrompt(ex.prompt)
                                examplesOpen = false
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text(
                                    text = ex.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = ex.blurb,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onPersonaPrompt(PersonaExamples.random(personaExample, personaPrompt).prompt)
                        examplesOpen = false
                    },
                ) {
                    Text("Surprise me")
                }
            },
            dismissButton = {
                TextButton(onClick = { examplesOpen = false }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun MoodChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        onClick = onClick,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

/**
 * A user-owned vibe slot: ☆ empty / ★ saved. Tap = apply the saved vibe, or —
 * when empty — capture the current slider setting. Long-press always saves the
 * current setting (the overwrite path). Styled to sit beside the MoodChips.
 */
@Composable
private fun UserVibeChip(label: String, filled: Boolean, selected: Boolean, onApply: () -> Unit, onSave: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.pointerInput(filled) {
            detectTapGestures(
                onTap = { if (filled) onApply() else onSave() },
                onLongPress = { onSave() },
            )
        },
    ) {
        Text(
            text = (if (filled) "★ " else "☆ ") + label,
            fontSize = 13.sp,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun VoiceRow(name: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (selected) "●" else "○",
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
        )
        Spacer(Modifier.width(8.dp))
        Text(name, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.weight(1f))
        if (selected) {
            Text("in use", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun SettingToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
