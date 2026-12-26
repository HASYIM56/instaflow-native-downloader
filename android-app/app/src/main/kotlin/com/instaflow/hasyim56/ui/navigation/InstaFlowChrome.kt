package com.instaflow.hasyim56.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.instaflow.hasyim56.R
import com.instaflow.hasyim56.ui.theme.AppThemeTokens

internal val M3StandardEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
internal val M3EmphasizedEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

/**
 * Top app bar structured after the Material 3 reference template:
 * 64dp height, left-aligned screen title, right-aligned icon & brand controls,
 * and scroll-reactive surface elevation + bottom divider.
 *
 * Uses existing InstaFlow theme tokens, Fredoka typography, and branding.
 */
@Composable
fun InstaFlowTopAppBar(
    title: String,
    scrolled: Boolean,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = AppThemeTokens.current
    val containerColor by animateColorAsState(
        targetValue = when {
            tokens.isVelorisStyle && scrolled -> tokens.bgGlassStrong
            tokens.isVelorisStyle -> Color(0x80070709)
            scrolled -> tokens.bgElevated
            else -> tokens.bgBase
        },
        animationSpec = tween(durationMillis = 200, easing = M3StandardEasing),
        label = "topBarContainer"
    )
    val dividerColor by animateColorAsState(
        targetValue = if (scrolled) {
            if (tokens.isCartoonStyle) tokens.borderMedium else tokens.borderSubtle
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 180, easing = M3StandardEasing),
        label = "topBarDivider"
    )

    Surface(
        color = containerColor,
        tonalElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("instaflow_top_bar")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(64.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp
                    ),
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = onToggleTheme,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .testTag("top_bar_theme_toggle")
                    ) {
                        Icon(
                            imageVector = if (tokens.isDark) {
                                Icons.Outlined.LightMode
                            } else {
                                Icons.Outlined.DarkMode
                            },
                            contentDescription = if (tokens.isDark) {
                                "Switch to light theme"
                            } else {
                                "Switch to dark theme"
                            },
                            tint = tokens.textSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(2.dp))

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(tokens.bgPill)
                            .border(1.dp, tokens.borderSubtle, CircleShape)
                            .semantics {
                                contentDescription = "Open Settings"
                                role = Role.Button
                            }
                            .clickable(onClick = onOpenSettings)
                            .testTag("top_bar_brand_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(
                                id = if (tokens.isDark) {
                                    R.drawable.h56_logo_light
                                } else {
                                    R.drawable.h56_logo_dark
                                }
                            ),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            HorizontalDivider(
                thickness = 1.dp,
                color = dividerColor
            )
        }
    }
}

/**
 * Secondary top app bar used for the single-slot detail destination.
 */
@Composable
fun InstaFlowDetailTopBar(
    title: String,
    scrolled: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = AppThemeTokens.current
    val containerColor by animateColorAsState(
        targetValue = when {
            tokens.isVelorisStyle && scrolled -> tokens.bgGlassStrong
            tokens.isVelorisStyle -> Color(0x80070709)
            scrolled -> tokens.bgElevated
            else -> tokens.bgBase
        },
        animationSpec = tween(durationMillis = 200, easing = M3StandardEasing),
        label = "detailTopBarContainer"
    )
    val dividerColor by animateColorAsState(
        targetValue = if (scrolled) {
            if (tokens.isCartoonStyle) tokens.borderMedium else tokens.borderSubtle
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 180, easing = M3StandardEasing),
        label = "detailTopBarDivider"
    )

    Surface(
        color = containerColor,
        tonalElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("detail_top_bar")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(64.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(tokens.bgCard, CircleShape)
                        .border(1.dp, tokens.borderSubtle, CircleShape)
                        .testTag("detail_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        tint = tokens.textPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }

                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp
                    ),
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            HorizontalDivider(
                thickness = 1.dp,
                color = dividerColor
            )
        }
    }
}

/**
 * Full-width Material 3 docked bottom navigation bar structured after the HTML reference:
 * - 80dp content height + system navigation bar inset
 * - Top hairline divider separating content cleanly
 * - 3 equal-width slots (Home, History, Settings)
 * - 64x32dp animated pill indicator expanding horizontally on active selection
 * - Crisp filled active icon vs outlined inactive icon, preserving InstaFlow's exact icon set
 * - Preserves InstaFlow's existing color tokens, contrast, badge styling, and Fredoka font
 */
@Composable
fun InstaFlowBottomNavBar(
    currentTab: AppTab,
    activeDownloadCount: Int,
    onSelectTab: (AppTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = AppThemeTokens.current
    val topDividerColor = if (tokens.isCartoonStyle) tokens.borderMedium else tokens.borderSubtle

    Surface(
        color = if (tokens.isVelorisStyle) tokens.bgGlassStrong else tokens.bgElevated,
        tonalElevation = 0.dp,
        shadowElevation = if (tokens.isCartoonStyle) 8.dp else 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("instaflow_bottom_nav")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = if (tokens.isCartoonStyle) 1.5.dp else 1.dp,
                color = topDividerColor
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .height(80.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                InstaFlowNavBarItem(
                    tab = AppTab.HOME,
                    isSelected = currentTab == AppTab.HOME,
                    selectedIcon = Icons.Filled.Home,
                    unselectedIcon = Icons.Outlined.Home,
                    badgeCount = 0,
                    onClick = { onSelectTab(AppTab.HOME) },
                    modifier = Modifier.weight(1f)
                )
                InstaFlowNavBarItem(
                    tab = AppTab.HISTORY,
                    isSelected = currentTab == AppTab.HISTORY,
                    selectedIcon = Icons.Filled.Download,
                    unselectedIcon = Icons.Outlined.Download,
                    badgeCount = activeDownloadCount,
                    onClick = { onSelectTab(AppTab.HISTORY) },
                    modifier = Modifier.weight(1f)
                )
                InstaFlowNavBarItem(
                    tab = AppTab.SETTINGS,
                    isSelected = currentTab == AppTab.SETTINGS,
                    selectedIcon = Icons.Filled.Settings,
                    unselectedIcon = Icons.Outlined.Settings,
                    badgeCount = 0,
                    onClick = { onSelectTab(AppTab.SETTINGS) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun InstaFlowNavBarItem(
    tab: AppTab,
    isSelected: Boolean,
    selectedIcon: ImageVector,
    unselectedIcon: ImageVector,
    badgeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = AppThemeTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val indicatorScaleX by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0.45f,
        animationSpec = tween(durationMillis = 260, easing = M3EmphasizedEasing),
        label = "navIndicatorScaleX_${tab.route}"
    )
    val indicatorAlpha by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = tween(durationMillis = 180, easing = M3StandardEasing),
        label = "navIndicatorAlpha_${tab.route}"
    )
    val iconScale by animateFloatAsState(
        targetValue = when {
            isPressed -> 0.92f
            isSelected -> 1.04f
            else -> 1f
        },
        animationSpec = tween(durationMillis = 150, easing = M3EmphasizedEasing),
        label = "navIconScale_${tab.route}"
    )
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        animationSpec = tween(durationMillis = 90, easing = M3StandardEasing),
        label = "navPressScale_${tab.route}"
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            isSelected && tokens.isVelorisStyle -> tokens.accentCream
            isSelected -> tokens.onAccent
            else -> tokens.textSecondary
        },
        animationSpec = tween(durationMillis = 180, easing = M3StandardEasing),
        label = "navIconTint_${tab.route}"
    )
    val labelColor by animateColorAsState(
        targetValue = when {
            isSelected && tokens.isVelorisStyle -> tokens.accentCream
            isSelected -> tokens.textPrimary
            else -> tokens.textSecondary
        },
        animationSpec = tween(durationMillis = 180, easing = M3StandardEasing),
        label = "navLabelColor_${tab.route}"
    )

    Column(
        modifier = modifier
            .fillMaxHeight()
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                selected = isSelected
                contentDescription = if (badgeCount > 0) {
                    "${tab.label}, $badgeCount active"
                } else {
                    tab.label
                }
            }
            .testTag("nav_tab_${tab.route}")
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .width(64.dp)
                .height(32.dp)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                },
            contentAlignment = Alignment.Center
        ) {
            // Animated Material 3 active pill indicator (kept separate so badge is never clipped)
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = indicatorScaleX
                        alpha = indicatorAlpha
                    }
                    .clip(CircleShape)
                    .background(if (tokens.isVelorisStyle) tokens.accentTint else tokens.accent, CircleShape)
                    .then(
                        if (tokens.isVelorisStyle) {
                            Modifier.border(1.dp, tokens.accentBorderSoft, CircleShape)
                        } else {
                            Modifier
                        }
                    )
            )

            BadgedBox(
                badge = {
                    if (badgeCount > 0) {
                        Badge(
                            containerColor = if (isSelected) tokens.onAccent else tokens.pastelPeach,
                            contentColor = if (isSelected) tokens.accent else Color(0xFF101115)
                        ) {
                            Text(
                                text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            ) {
                Icon(
                    imageVector = if (isSelected) selectedIcon else unselectedIcon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        }
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = tab.label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                letterSpacing = 0.1.sp
            ),
            color = labelColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
