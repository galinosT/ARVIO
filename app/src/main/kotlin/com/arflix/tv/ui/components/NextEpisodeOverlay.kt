package com.arflix.tv.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.arflix.tv.ui.theme.ArflixTypography
import com.arflix.tv.ui.theme.Pink
import com.arflix.tv.ui.theme.TextPrimary
import com.arflix.tv.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import com.arflix.tv.R
import com.arflix.tv.ui.theme.BackgroundElevated

/**
 * Next episode overlay shown at the end of an episode
 * Matches the webapp's "Up Next" modal design
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun NextEpisodeOverlay(
    isVisible: Boolean,
    showTitle: String,
    episodeTitle: String,
    seasonNumber: Int,
    episodeNumber: Int,
    episodeImage: String?,
    countdownSeconds: Int = 10,
    focusedButtonOverride: Int? = null,
    onFocusedButtonChange: ((Int) -> Unit)? = null,
    onPlayNext: () -> Unit,
    onCancel: () -> Unit
) {
    var internalFocusedButton by remember(isVisible) { mutableIntStateOf(0) } // 0 = play, 1 = cancel
    var countdown by remember(isVisible) { mutableIntStateOf(countdownSeconds) }
    var progress by remember(isVisible) { mutableFloatStateOf(1f) }
    var actionTaken by remember(seasonNumber, episodeNumber) { mutableStateOf(false) }
    val overlayFocusRequester = remember { FocusRequester() }
    val focusedButton = focusedButtonOverride ?: internalFocusedButton
    fun updateFocusedButton(value: Int) {
        val clamped = value.coerceIn(0, 1)
        if (focusedButtonOverride == null) {
            internalFocusedButton = clamped
        }
        onFocusedButtonChange?.invoke(clamped)
    }
    fun playNextOnce() {
        if (actionTaken) return
        actionTaken = true
        onPlayNext()
    }
    fun cancelOnce() {
        if (actionTaken) return
        actionTaken = true
        onCancel()
    }

    LaunchedEffect(isVisible) {
        if (isVisible) {
            runCatching { overlayFocusRequester.requestFocus() }
        }
    }

    // Countdown timer
    LaunchedEffect(isVisible, seasonNumber, episodeNumber) {
        if (isVisible) {
            countdown = countdownSeconds
            while (countdown > 0 && !actionTaken) {
                delay(1000)
                countdown--
                progress = countdown.toFloat() / countdownSeconds.toFloat()
            }
            if (countdown == 0 && !actionTaken) {
                playNextOnce()
            }
        }
    }

    BackHandler(enabled = isVisible) {
        onCancel()
    }

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn() + slideInHorizontally(initialOffsetX = { it }),
        exit = fadeOut() + slideOutHorizontally(targetOffsetX = { it })
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(overlayFocusRequester)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) {
                        when (event.key) {
                            Key.Back, Key.Escape -> {
                                cancelOnce()
                                true
                            }
                            Key.DirectionLeft -> {
                                updateFocusedButton(focusedButton - 1)
                                true
                            }
                            Key.DirectionRight -> {
                                updateFocusedButton(focusedButton + 1)
                                true
                            }
                            Key.Enter, Key.DirectionCenter -> {
                                when (focusedButton) {
                                    0 -> playNextOnce()
                                    1 -> cancelOnce()
                                }
                                true
                            }
                            else -> false
                        }
                    } else false
                }
                .focusable(),
            contentAlignment = Alignment.BottomEnd
        ) {
            // GMC: a glass card, bottom right. A ring around Play counts down.
            val cardShape = RoundedCornerShape(30.dp)
            Row(
                modifier = Modifier
                    .padding(48.dp)
                    .width(560.dp)
                    .gmcPanel(cardShape)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(176.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(18.dp))
                ) {
                    if (episodeImage != null) {
                        AsyncImage(
                            model = episodeImage,
                            contentDescription = episodeTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.White.copy(alpha = 0.08f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.next).uppercase() + " · " +
                            stringResource(R.string.player_season_episode_short, seasonNumber, episodeNumber),
                        style = ArflixTypography.label.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold),
                        color = Color.White.copy(alpha = 0.6f),
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = showTitle,
                        style = ArflixTypography.cardTitle,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (episodeTitle.isNotBlank() && episodeTitle != showTitle) {
                        Text(
                            text = episodeTitle,
                            style = ArflixTypography.caption,
                            color = Color.White.copy(alpha = 0.75f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.component_next_in_seconds, countdown),
                        style = ArflixTypography.caption,
                        color = Color.White.copy(alpha = 0.75f)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                // Play with the countdown ring
                Box(
                    modifier = Modifier.size(68.dp),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 3.dp.toPx()
                        val inset = stroke / 2f
                        val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
                        val topLeft = androidx.compose.ui.geometry.Offset(inset, inset)
                        drawArc(
                            color = Color.White.copy(alpha = 0.2f),
                            startAngle = 0f, sweepAngle = 360f, useCenter = false,
                            topLeft = topLeft, size = arcSize,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke)
                        )
                        drawArc(
                            color = Color.White,
                            startAngle = -90f, sweepAngle = 360f * progress, useCenter = false,
                            topLeft = topLeft, size = arcSize,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(
                                width = stroke,
                                cap = androidx.compose.ui.graphics.StrokeCap.Round
                            )
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .gmcGlass(CircleShape, focused = focusedButton == 0, primary = focusedButton == 0)
                            .clickable { playNextOnce() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = stringResource(R.string.play),
                            tint = gmcGlassContent(focusedButton == 0),
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .gmcGlass(CircleShape, focused = focusedButton == 1)
                        .clickable { cancelOnce() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cancel),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
