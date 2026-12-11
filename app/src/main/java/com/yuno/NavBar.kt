package com.yuno

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

// Floating capsule: full width minus gutters, every tab shows its label.
// Mini-player still sits 8 dp above it. Height stays 62 dp, the same the Shorts bar morphs from.
internal val NavHeight = 62.dp
/** How wide the floating bars are ever allowed to get. */
internal val FloatingBarMaxWidth = 440.dp
/** Side margin of the nav and the mini player. The same inset as the lists ([PageGutter]). */
internal val NavBarGutter = PageGutter
/** How far above the navigation inset the bar sits. */
internal val NavBarLift = 0.dp
/** The bar never sits closer than a gesture inset. */
internal val GestureBarFloor = 0.dp
/** List clearance with nothing playing, and with a video up. */
internal val ListBottomIdle = 96.dp
internal val ListBottomPlaying = 180.dp
private val TabPillInset = 0.dp
private val TabIconSize = 24.dp
private val TabIconLabelGap = 3.dp
private val TabVerticalPadding = 6.dp
private val TabRowGap = 0.dp

@Composable
internal fun tabLabelStyle(): TextStyle =
    MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.1.sp,
        lineHeight = 13.sp,
    )
/** How far the selection pill stretches along its travel. */
private const val PillStretch = 0.16f
private const val PillSquash = 0.5f
internal val GlassSpring = spring<Float>(dampingRatio = 0.72f, stiffness = 320f)

/**
 * Floating capsule: full width minus gutters, every tab showing its label.
 *
 * Tabs: tonal surfaceVariant with a wide, very soft shadow; the active tab grows and
 * reveals its label on a full-primary pill. No ripple, no outline. The pill is only ever
 * the tabs — the open player keeps its controls on the video (VideoView.kt), so a tab is
 * one tap away however the player looks, and picking one folds the player to the mini-player.
 *
 * 0.5.50: on the Shorts tab the tabs drop out and the pill's tone fades along [shorts] (0..1)
 * while the glass bar (Shorts.kt) splits out of the same spot; [tabsEnabled] is off meanwhile.
 */
@Composable
internal fun NavPill(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
    shorts: () -> Float = { 0f },
    tabsEnabled: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    val reduced = rememberReducedMotion()
    Column(
        modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = 1f - shortsBarFade(shorts()) }
            .background(c.background.copy(alpha = 0.95f))
            .navigationBarsPadding(),
    ) {
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.outline.copy(alpha = 0.35f)))
        Box(Modifier.fillMaxWidth().height(NavHeight)) {
            CompositionLocalProvider(LocalContentColor provides c.onSurfaceVariant) {
                GlassTabRow(
                    selected = selected,
                    onSelect = onSelect,
                    shorts = shorts,
                    tabsEnabled = tabsEnabled,
                    reduced = reduced,
                )
            }
        }
    }
}

@Composable
private fun GlassTabRow(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    shorts: () -> Float,
    tabsEnabled: Boolean,
    reduced: Boolean,
) {
    val c = MaterialTheme.colorScheme
    val view = LocalView.current
    val shown = Tab.entries.filter { tab ->
        when (tab) {
            Tab.Shorts -> ShortsSetting.isVisible
            Tab.Subscriptions -> ThemeSettings.showSubsInBottomBar
            else -> true
        }
    }
    val glassSpec: AnimationSpec<Float> = if (reduced) snap() else GlassSpring
    val selectedTint = c.onSurface

    Row(
        Modifier.fillMaxSize().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        shown.forEachIndexed { i, t ->
            val active = t == selected
            val tint by animateColorAsState(
                if (active) selectedTint else c.onSurfaceVariant,
                tween(180),
                label = "tabTint",
            )
            val scale by animateFloatAsState(if (active) 1.05f else 1f, glassSpec, label = "tabScale")
            val interaction = remember(t) { MutableInteractionSource() }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val sp = shorts()
                        val d = shortsTabDrop(sp, i)
                        alpha = if (i == 0) 1f - shortsHomeFade(sp) else 1f - d
                        translationY = 16.dp.toPx() * d
                        scaleX = 1f - 0.15f * d
                        scaleY = scaleX
                    }
                    .then(
                        if (!tabsEnabled) Modifier
                        else Modifier.clickable(interactionSource = interaction, indication = null) {
                            if (!active) view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                            onSelect(t)
                        },
                    )
                    .padding(vertical = TabVerticalPadding),
            ) {
                Icon(
                    if (active) t.selectedIcon else t.icon,
                    contentDescription = t.label,
                    tint = tint,
                    modifier = Modifier.size(TabIconSize).graphicsLayer {
                        scaleX = scale * t.iconScale
                        scaleY = scale * t.iconScale
                    },
                )
                Spacer(Modifier.height(TabIconLabelGap))
                Text(
                    text = t.label,
                    style = tabLabelStyle(),
                    color = tint,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
            }
        }
    }
}

