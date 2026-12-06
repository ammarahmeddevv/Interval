package com.nuvio.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.components.ProfileAvatarCircle
import com.nuvio.tv.ui.navigation.NuvioNavHost
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.screens.collection.trapHorizontalFocus
import com.nuvio.tv.ui.theme.HankenGroteskFamily
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.PageTint
import com.nuvio.tv.ui.util.rememberDrawerItemFocusRequesters
import kotlinx.coroutines.delay
import java.util.Date

private val Ink = Color(0xFFF5F3EF)
private val Soft = Color(0xFFCFC9C2)
private val PillShape = RoundedCornerShape(percent = 50)

/**
 * Interval's navigation (design board 1): a quiet bar across the top instead of the side menu.
 * It stays out of the picture until it is wanted: Up from the top of a page or Back brings it
 * down with focus on the current page; Down, or picking a page, hands focus back to the page.
 */
@Composable
internal fun TopBarScaffold(
    longPressBackHeld: MutableState<Boolean>,
    navController: NavHostController,
    startDestination: String,
    currentRoute: String?,
    rootRoutes: Set<String>,
    drawerItems: List<DrawerItem>,
    selectedDrawerRoute: String?,
    activeProfileName: String,
    activeProfileColorHex: String,
    activeProfileAvatarImageUrl: String?,
    showProfileSelector: Boolean,
    onSwitchProfile: () -> Unit,
    onNavigate: (String) -> Unit,
    onExitApp: () -> Unit
) {
    val onRoot = currentRoute in rootRoutes
    val focusRequesters = rememberDrawerItemFocusRequesters(drawerItems)
    val contentFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var barOpen by remember { mutableStateOf(false) }
    var barHasFocus by remember { mutableStateOf(false) }
    var pendingBarFocus by remember { mutableStateOf(false) }

    fun openBar() {
        barOpen = true
        pendingBarFocus = true
    }

    LaunchedEffect(currentRoute) {
        longPressBackHeld.value = false
        if (!onRoot) barOpen = false
    }

    // Focus the current page's item once the bar is on screen.
    LaunchedEffect(barOpen, pendingBarFocus) {
        if (!barOpen || !pendingBarFocus) return@LaunchedEffect
        val target = selectedDrawerRoute ?: drawerItems.firstOrNull()?.route
        repeat(2) { withFrameNanos { } }
        target?.let { focusRequesters[it] }?.let { runCatching { it.requestFocus() } }
        pendingBarFocus = false
    }

    // The bar goes away as soon as focus leaves it (Down, or a page taking focus after a pick).
    LaunchedEffect(barHasFocus, pendingBarFocus) {
        if (barOpen && !barHasFocus && !pendingBarFocus) barOpen = false
    }

    BackHandler(enabled = onRoot && !barOpen) { openBar() }
    BackHandler(enabled = onRoot && barOpen) {
        if (longPressBackHeld.value) return@BackHandler
        onExitApp()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { keyEvent ->
                // Long-press Back on a root page opens the bar straight away, past the page's own Back.
                if (keyEvent.key != Key.Back) return@onPreviewKeyEvent false
                if (keyEvent.type == KeyEventType.KeyDown && onRoot && !barOpen && keyEvent.nativeKeyEvent.isLongPress) {
                    if (!longPressBackHeld.value) {
                        longPressBackHeld.value = true
                        openBar()
                    }
                    return@onPreviewKeyEvent true
                }
                if (longPressBackHeld.value) {
                    if (keyEvent.type == KeyEventType.KeyUp) longPressBackHeld.value = false
                    return@onPreviewKeyEvent true
                }
                false
            }
            .onKeyEvent { keyEvent ->
                // Up with nothing above it on a root page reaches the bar.
                if (onRoot && !barHasFocus && keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.DirectionUp) {
                    if (!focusManager.moveFocus(FocusDirection.Up)) openBar()
                    true
                } else {
                    false
                }
            }
    ) {
        CompositionLocalProvider(
            LocalSidebarExpanded provides barOpen,
            LocalRootContentInset provides 0.dp,
            LocalContentFocusRequester provides contentFocusRequester
        ) {
            NuvioNavHost(
                navController = navController,
                startDestination = startDestination,
                hideBuiltInHeaders = false,
                discoverIsRoot = Screen.Discover.route in rootRoutes
            )
        }

        AnimatedVisibility(
            visible = onRoot && barOpen,
            enter = fadeIn() + slideInVertically { -it / 3 },
            exit = fadeOut() + slideOutVertically { -it / 3 }
        ) {
            val pageColour = NuvioTheme.colors.Background
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .drawBehind {
                        // The page's own artwork colour, solid behind the bar, fading out over what is under it.
                        val tint = PageTint.source?.invoke() ?: pageColour
                        drawRect(Brush.verticalGradient(0f to tint, 0.6f to tint, 1f to Color.Transparent))
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 48.dp, end = 48.dp, top = 22.dp)
                        .onFocusChanged { barHasFocus = it.hasFocus }
                        .trapHorizontalFocus()
                        .onKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.DirectionUp) return@onKeyEvent true
                            if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.DirectionDown) {
                                if (!focusManager.moveFocus(FocusDirection.Down)) runCatching { contentFocusRequester.requestFocus() }
                                return@onKeyEvent true
                            }
                            false
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Interval",
                        color = Ink,
                        fontSize = 20.sp,
                        fontFamily = HankenGroteskFamily,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.3).sp,
                        modifier = Modifier.padding(end = 18.dp)
                    )

                    fun pick(route: String) {
                        keyboardController?.hide()
                        onNavigate(route)
                        navigateToDrawerRoute(navController, currentRoute, route)
                        // The same page again (Home scrolls back to the top): straight back into it.
                        if (route == currentRoute) focusManager.moveFocus(FocusDirection.Down)
                    }

                    val settingsRoute = Screen.Settings.route
                    drawerItems.filter { it.route != settingsRoute }.forEach { item ->
                        BarPill(
                            label = item.label,
                            selected = item.route == selectedDrawerRoute,
                            focusRequester = focusRequesters.getValue(item.route),
                            onClick = { pick(item.route) }
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    if (showProfileSelector && activeProfileName.isNotEmpty()) {
                        BarButton(description = activeProfileName, selected = false, focusRequester = null, onClick = onSwitchProfile) {
                            ProfileAvatarCircle(
                                name = activeProfileName,
                                colorHex = activeProfileColorHex,
                                size = 28.dp,
                                avatarImageUrl = activeProfileAvatarImageUrl,
                                imageCrossfade = false
                            )
                        }
                    }
                    drawerItems.firstOrNull { it.route == settingsRoute }?.let { item ->
                        BarButton(
                            description = item.label,
                            selected = item.route == selectedDrawerRoute,
                            focusRequester = focusRequesters.getValue(item.route),
                            onClick = { pick(item.route) }
                        ) { focused ->
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = null,
                                tint = if (focused) Color.Black else Ink,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Spacer(Modifier.size(10.dp))
                    BarClock()
                }
            }
        }
    }
}

/** A page in the bar: soft text, a faint pill on the current page, white when focused. */
@Composable
/** A pill: white when focused, a soft fill when selected. Also the chips on Library (board 3). */
internal fun BarPill(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .background(
                color = when {
                    focused -> Color.White
                    selected -> Color.White.copy(alpha = 0.16f)
                    else -> Color.Transparent
                },
                shape = PillShape
            )
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .semantics {
                role = Role.Tab
                this.selected = selected
            }
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = when {
                focused -> Color.Black
                selected -> Ink
                else -> Soft
            },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (focused || selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

/** A round button at the right of the bar (profile, Settings). */
@Composable
private fun BarButton(
    description: String,
    selected: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
    content: @Composable (focused: Boolean) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .size(40.dp)
            .background(
                color = when {
                    focused -> Color.White
                    selected -> Color.White.copy(alpha = 0.16f)
                    else -> Color.Transparent
                },
                shape = CircleShape
            )
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .semantics {
                role = Role.Button
                contentDescription = description
                this.selected = selected
            },
        contentAlignment = Alignment.Center
    ) {
        content(focused)
    }
}

/** The time, in the device's 12 or 24 hour style, on a dark pill as on the board. */
@Composable
private fun BarClock() {
    val context = LocalContext.current
    val format = remember(context) { android.text.format.DateFormat.getTimeFormat(context) }
    var now by remember { mutableStateOf(format.format(Date())) }
    LaunchedEffect(format) {
        while (true) {
            now = format.format(Date())
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    Text(
        text = now,
        color = Ink,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .background(Color.Black.copy(alpha = 0.35f), PillShape)
            .padding(horizontal = 14.dp, vertical = 5.dp)
    )
}
