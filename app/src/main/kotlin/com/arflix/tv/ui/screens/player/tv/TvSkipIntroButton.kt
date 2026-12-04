@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.arflix.tv.ui.screens.player.tv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.arflix.tv.R
import com.arflix.tv.data.repository.SkipInterval
import com.arflix.tv.ui.theme.ArflixTypography
import com.arflix.tv.ui.components.GmcPanel
import com.arflix.tv.ui.components.gmcGlass
import kotlinx.coroutines.delay

/**
 * In-player skip button (TV remote friendly).
 * Appears during active skip intervals (intro/recap/outro/OP/ED).
 */
@Composable
fun TvSkipIntroButton(
    interval: SkipInterval?,
    dismissed: Boolean,
    controlsVisible: Boolean,
    onSkip: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    val shouldShow = interval != null && !dismissed
    var autoHidden by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }

    // Reset auto-hide when interval changes
    LaunchedEffect(interval?.startMs, interval?.endMs, interval?.type) {
        autoHidden = false
    }

    // Auto-hide after 15s
    LaunchedEffect(shouldShow, autoHidden) {
        if (shouldShow && !autoHidden) {
            delay(15_000)
            autoHidden = true
        }
    }

    // If user brings up controls, let it reappear
    LaunchedEffect(controlsVisible) {
        if (controlsVisible && autoHidden && interval != null && !dismissed) {
            autoHidden = false
        }
    }

    val isVisible = shouldShow && (!autoHidden || controlsVisible)

    // When visible while controls are hidden, take focus so Enter skips immediately.
    LaunchedEffect(isVisible) {
        if (isVisible && !controlsVisible) {
            delay(160)
            runCatching { focusRequester.requestFocus() }
        }
    }

    // GMC: a glass pill. Focus keeps the same glass and only brightens the rim (no fill, no scale).
    val shape = RoundedCornerShape(percent = 50)

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn(tween(240)) + scaleIn(tween(240), initialScale = 0.88f),
        exit = fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.92f),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .focusRequester(focusRequester)
                .onFocusChanged { isFocused = it.isFocused }
                .onKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) {
                        when (event.key) {
                            Key.Enter, Key.DirectionCenter -> {
                                onSkip()
                                true
                            }
                            else -> false
                        }
                    } else false
                }
                .focusable()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onSkip() }
                .gmcGlass(shape, focused = false)
                .then(
                    if (isFocused) Modifier.border(1.5.dp, GmcPanel.FocusRim, shape)
                    else Modifier
                )
                .padding(horizontal = 22.dp, vertical = 11.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = skipLabel(interval?.type),
                style = ArflixTypography.body.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White
            )
        }
    }
}

// The interval type keys stay English — they come from the skip-times API and are matched
// here; only the rendered button label is localized.
@Composable
private fun skipLabel(type: String?): String = stringResource(
    when (type) {
        "op", "mixed-op", "intro" -> R.string.player_skip_intro
        "recap" -> R.string.player_skip_recap
        "ed", "mixed-ed", "outro" -> R.string.player_skip_ending
        else -> R.string.player_skip
    }
)
