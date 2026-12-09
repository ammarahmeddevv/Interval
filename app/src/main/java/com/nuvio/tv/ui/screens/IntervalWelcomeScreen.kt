package com.nuvio.tv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.ExperienceModeDataStore
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.domain.model.ExperienceMode
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.domain.model.PROFILE_AVATAR_COLORS
import com.nuvio.tv.ui.screens.home.HeroButton
import com.nuvio.tv.ui.theme.HankenGroteskFamily
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Where the welcome hands over once it is done: Home, or the page a step's button names. */
enum class WelcomeExit { HOME, ADDONS, JOURNAL, TRAKT }

@HiltViewModel
class IntervalWelcomeViewModel @Inject constructor(
    private val profileManager: ProfileManager,
    private val experienceModeDataStore: ExperienceModeDataStore,
    private val layoutPreferenceDataStore: LayoutPreferenceDataStore
) : ViewModel() {
    val profiles = profileManager.profiles

    /** Renames and recolours the first profile; nothing is written when neither changed. */
    suspend fun saveFirstProfile(name: String, colorHex: String) {
        val first = profileManager.profiles.value.firstOrNull { it.isPrimary } ?: return
        val trimmed = name.trim().ifBlank { first.name }
        if (trimmed != first.name || colorHex != first.avatarColorHex) {
            profileManager.updateProfile(first.copy(name = trimmed, avatarColorHex = colorHex))
        }
    }

    /** Spec 4.1: no Essential/Advanced fork and no layout pick on first run; a later run changes neither. */
    suspend fun finish() {
        if (experienceModeDataStore.mode.first() == null) experienceModeDataStore.setMode(ExperienceMode.ADVANCED)
        if (!layoutPreferenceDataStore.hasChosenLayout.first()) layoutPreferenceDataStore.setLayout(HomeLayout.MODERN)
        experienceModeDataStore.setAddonSetupSkipped(true)
    }
}

private val Ink = Color(0xFFF5F3EF)
private val Quiet = Color(0xFFF5F3EF).copy(alpha = 0.62f)
private const val STEPS = 4

/** Spec 4.1: Welcome, Who's watching, Add sources, Bring your history. Every step after the first can be skipped. */
@Composable
fun IntervalWelcomeScreen(
    onExit: () -> Unit,
    onFinished: (WelcomeExit) -> Unit,
    viewModel: IntervalWelcomeViewModel = hiltViewModel()
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val profiles by viewModel.profiles.collectAsState()
    val first = profiles.firstOrNull { it.isPrimary }
    var name by rememberSaveable(first?.id) { mutableStateOf(first?.name.orEmpty()) }
    var colorHex by rememberSaveable(first?.id) { mutableStateOf(first?.avatarColorHex ?: PROFILE_AVATAR_COLORS[1]) }

    fun finish(exit: WelcomeExit) {
        scope.launch {
            viewModel.finish()
            onFinished(exit)
        }
    }

    BackHandler { if (step == 0) onExit() else step-- }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E0E0F))
            .padding(start = 120.dp, end = 120.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        AnimatedContent(targetState = step, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "welcomeStep") { shown ->
            val primaryFocus = remember { FocusRequester() }
            LaunchedEffect(shown) {
                repeat(2) { withFrameNanos { } }
                runCatching { primaryFocus.requestFocus() }
            }
            Column(modifier = Modifier.widthIn(max = 720.dp)) {
                if (shown > 0) {
                    Text(stringResource(R.string.interval_welcome_step, shown + 1, STEPS), color = Quiet, fontSize = 15.sp)
                    Spacer(Modifier.height(14.dp))
                }
                when (shown) {
                    0 -> {
                        Text(
                            "Interval",
                            color = Ink,
                            fontSize = 96.sp,
                            lineHeight = 96.sp,
                            fontFamily = HankenGroteskFamily,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.04).em
                        )
                        Spacer(Modifier.height(16.dp))
                        Body(stringResource(R.string.interval_welcome_pitch))
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.interval_welcome_fork), color = Quiet, fontSize = 16.sp)
                        Actions {
                            HeroButton(stringResource(R.string.interval_welcome_start), primary = true, onClick = { step = 1 }, modifier = Modifier.focusRequester(primaryFocus))
                        }
                    }
                    1 -> {
                        Heading(stringResource(R.string.interval_welcome_who_title))
                        Body(stringResource(R.string.interval_welcome_who_body))
                        Spacer(Modifier.height(26.dp))
                        NameField(name, onChange = { name = it })
                        Spacer(Modifier.height(22.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            PROFILE_AVATAR_COLORS.forEach { hex ->
                                Swatch(hex, selected = hex == colorHex, onClick = { colorHex = hex })
                            }
                        }
                        Actions {
                            HeroButton(stringResource(R.string.interval_welcome_continue), primary = true, onClick = {
                                scope.launch {
                                    viewModel.saveFirstProfile(name, colorHex)
                                    step = 2
                                }
                            }, modifier = Modifier.focusRequester(primaryFocus))
                            HeroButton(stringResource(R.string.interval_welcome_skip), primary = false, onClick = { step = 2 })
                        }
                    }
                    2 -> {
                        Heading(stringResource(R.string.interval_welcome_sources_title))
                        Body(stringResource(R.string.interval_welcome_sources_body))
                        Actions {
                            HeroButton(stringResource(R.string.interval_stream_add_addon), primary = true, onClick = { finish(WelcomeExit.ADDONS) }, modifier = Modifier.focusRequester(primaryFocus))
                            HeroButton(stringResource(R.string.interval_welcome_later), primary = false, onClick = { step = 3 })
                        }
                    }
                    else -> {
                        Heading(stringResource(R.string.interval_welcome_history_title))
                        Body(stringResource(R.string.interval_welcome_history_body))
                        Actions {
                            HeroButton(stringResource(R.string.interval_welcome_letterboxd), primary = true, onClick = { finish(WelcomeExit.JOURNAL) }, modifier = Modifier.focusRequester(primaryFocus))
                            HeroButton(stringResource(R.string.interval_welcome_trakt), primary = false, onClick = { finish(WelcomeExit.TRAKT) })
                            HeroButton(stringResource(R.string.interval_welcome_skip), primary = false, onClick = { finish(WelcomeExit.HOME) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, color = Ink, fontSize = 48.sp, fontFamily = HankenGroteskFamily, fontWeight = FontWeight.Bold, letterSpacing = (-0.03).em)
    Spacer(Modifier.height(14.dp))
}

@Composable
private fun Body(text: String) {
    Text(text, color = Ink.copy(alpha = 0.86f), fontSize = 20.sp, lineHeight = 30.sp)
}

@Composable
private fun Actions(content: @Composable () -> Unit) {
    Spacer(Modifier.height(40.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}

@Composable
private fun NameField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    BasicTextField(
        value = value,
        onValueChange = { onChange(it.take(24)) },
        singleLine = true,
        textStyle = TextStyle(color = Ink, fontSize = 22.sp),
        cursorBrush = SolidColor(Ink),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
        modifier = modifier
            .width(420.dp)
            .onFocusChanged { focused = it.isFocused }
            // A single-line field still swallows Up and Down on a remote, so hand them on.
            .onPreviewKeyEvent { event ->
                val direction = when (event.key) {
                    androidx.compose.ui.input.key.Key.DirectionDown -> androidx.compose.ui.focus.FocusDirection.Down
                    androidx.compose.ui.input.key.Key.DirectionUp -> androidx.compose.ui.focus.FocusDirection.Up
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
                    keyboard?.hide()
                    focusManager.moveFocus(direction)
                }
                true
            }
            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .border(2.dp, if (focused) Ink else Color.Transparent, RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp)
    )
}

@Composable
private fun Swatch(hex: String, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colour = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Gray)
    Box(
        modifier = Modifier
            .size(44.dp)
            .onFocusChanged { focused = it.isFocused }
            .border(3.dp, if (focused) Ink else if (selected) Ink.copy(alpha = 0.45f) else Color.Transparent, CircleShape)
            .padding(6.dp)
            .background(colour, CircleShape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .semantics {
                role = Role.RadioButton
                this.selected = selected
                contentDescription = hex
            },
        contentAlignment = Alignment.Center
    ) {
        if (selected) Box(Modifier.size(10.dp).background(Color.White, CircleShape))
    }
}

/** Settings > About's "Show the welcome again": clears the first-run mark, so the welcome opens straight away. */
@HiltViewModel
class WelcomeAgainViewModel @Inject constructor(
    private val onboarding: com.nuvio.tv.data.local.AppOnboardingDataStore
) : ViewModel() {
    fun showAgain() {
        viewModelScope.launch { onboarding.setHasSeenAuthQrOnFirstLaunch(false) }
    }
}
