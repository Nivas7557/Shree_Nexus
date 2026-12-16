package tv.shree.nexus.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import tv.shree.nexus.engine.YourTubePluginStatus

private const val OFFICIAL_MEDIA_PLUGIN_REPO = "Nivas7557/Shree_Media_Plugins"

/**
 * Enhanced Android TV D-Pad & Pointer-Hover Plugin Repository List UI.
 * Displays saved extension repositories as rich focus-animated glass cards with smooth spring
 * scale, vertical lift, dynamic glowing elevation, animated focus indicator bar, 1-click Sync,
 * and an inline form to add custom GitHub `owner/repo` plugin sources.
 */
@Composable
fun PluginRepositoryListSection(
    activeRepo: String,
    savedRepos: List<String>,
    pluginStatus: YourTubePluginStatus,
    palette: NexusPalette,
    onSelectRepo: (String) -> Unit,
    onAddRepo: (String) -> Unit,
    onRemoveRepo: (String) -> Unit,
    onSyncActiveRepo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    var draftRepoSlug by remember { mutableStateOf("") }

    // Always ensure the official companion repo and currently active repo appear in the ordered list
    val displayRepos = remember(savedRepos, activeRepo) {
        (listOf(OFFICIAL_MEDIA_PLUGIN_REPO, activeRepo) + savedRepos)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(tokens.radiusLg))
            .background(palette.cardSurfaceBase.copy(alpha = 0.84f))
            .border(metrics.hairlineWidth, palette.glossyBorderBrush(focused = false, selected = false), RoundedCornerShape(tokens.radiusLg))
            .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceMd),
        verticalArrangement = Arrangement.spacedBy(tokens.spaceMd)
    ) {
        // Section header with live .dex extension status and primary Sync/Update trigger
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = tokens.spaceSm),
                verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.5f)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "PLUGIN REPOSITORIES (.dex)",
                        color = palette.accent,
                        fontSize = metrics.captionSp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${displayRepos.size} SOURCE${if (displayRepos.size == 1) "" else "S"}",
                        color = Color.Black,
                        fontSize = metrics.microSp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(tokens.radiusSm * 0.6f))
                            .background(palette.accent)
                            .padding(horizontal = tokens.spaceXs, vertical = tokens.spaceXs * 0.3f)
                    )
                }
                Text(
                    text = pluginStatus.statusMessage,
                    color = palette.textSecondary,
                    fontSize = metrics.captionSp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .testTag("plugin_repo_sync_button")
                    .tvGlassFocusable(
                        palette = palette,
                        isSelected = !pluginStatus.isInstalled || pluginStatus.isSyncing,
                        cornerRadius = tokens.radiusMd
                    ) {
                        onSyncActiveRepo()
                    }
                    .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = when {
                        pluginStatus.isSyncing -> "Syncing..."
                        pluginStatus.isInstalled -> "Update .dex"
                        else -> "Download .dex"
                    },
                    color = if (!pluginStatus.isInstalled || pluginStatus.isSyncing) palette.accent else palette.textPrimary,
                    fontSize = metrics.labelSp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Animated TV D-Pad focusable repository list cards
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(tokens.spaceSm)
        ) {
            displayRepos.forEach { repoSlug ->
                val isActive = repoSlug.equals(activeRepo.trim(), ignoreCase = true)
                val isOfficial = repoSlug.equals(OFFICIAL_MEDIA_PLUGIN_REPO, ignoreCase = true)
                PluginRepositoryListCard(
                    repoSlug = repoSlug,
                    isOfficial = isOfficial,
                    isActive = isActive,
                    pluginStatus = pluginStatus,
                    palette = palette,
                    onSelect = { onSelectRepo(repoSlug) },
                    onRemove = if (!isOfficial) {
                        { onRemoveRepo(repoSlug) }
                    } else {
                        null
                    }
                )
            }
        }

        // Inline Add Custom GitHub Plugin Repository bar (owner/repo)
        Column(verticalArrangement = Arrangement.spacedBy(tokens.spaceXs)) {
            Text(
                text = "Add Custom Extension Repository (GitHub owner/repo)",
                color = palette.textSecondary,
                fontSize = metrics.captionSp,
                fontWeight = FontWeight.Medium
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvGlassTextField(
                    value = draftRepoSlug,
                    onValueChange = { draftRepoSlug = it },
                    placeholder = "owner/Shree_Media_Plugins",
                    palette = palette,
                    fontSize = metrics.labelSp,
                    cornerRadius = tokens.radiusMd,
                    backgroundColor = Color(0x55000000),
                    imeAction = ImeAction.Done,
                    onSubmitText = { raw ->
                        val cleaned = sanitizePluginRepoSlug(raw)
                        if (cleaned != null) {
                            onAddRepo(cleaned)
                            draftRepoSlug = ""
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .testTag("plugin_repo_add_button")
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = draftRepoSlug.contains("/"),
                            cornerRadius = tokens.radiusMd
                        ) {
                            val cleaned = sanitizePluginRepoSlug(draftRepoSlug)
                            if (cleaned != null) {
                                onAddRepo(cleaned)
                                draftRepoSlug = ""
                            }
                        }
                        .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Add Repo",
                        color = palette.textPrimary,
                        fontSize = metrics.labelSp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

// Clean GitHub owner/repo slug (accepts full https://github.com/owner/repo URLs or owner/repo shorthand)
private fun sanitizePluginRepoSlug(raw: String): String? {
    val trimmed = raw.trim()
        .removePrefix("https://github.com/")
        .removePrefix("http://github.com/")
        .removePrefix("github.com/")
        .trim('/')
        .removeSuffix(".git")
    val parts = trimmed.split('/').filter { it.isNotBlank() }
    if (parts.size < 2) return null
    return "${parts[0]}/${parts[1]}"
}

/**
 * Single focus-animated Plugin Repository card tuned specifically for Android TV D-Pad remote
 * navigation and mouse/air-mouse hover:
 * - Spring scale (1.045f focused / 1.022f hovered / 1.0f idle)
 * - Dynamic glowing shadow elevation (18.dp focused / 11.dp hovered / 4.dp active)
 * - Vertical float lift (-4.dp focused) + expanding leading focus accent bar
 * - Sibling Delete pill outside the main card node so there are zero nested-focusable traps.
 */
@Composable
private fun PluginRepositoryListCard(
    repoSlug: String,
    isOfficial: Boolean,
    isActive: Boolean,
    pluginStatus: YourTubePluginStatus,
    palette: NexusPalette,
    onSelect: () -> Unit,
    onRemove: (() -> Unit)?
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    var isFocused by remember { mutableStateOf(false) }
    val hoverSource = remember { MutableInteractionSource() }
    val isHovered by hoverSource.collectIsHoveredAsState()
    val isHighlighted = isFocused || isHovered
    val cardShape = remember(tokens.radiusLg) { RoundedCornerShape(tokens.radiusLg) }

    // Tight critically-damped 60fps spring animations for Android TV D-Pad focus & hover (zero GPU shadow blur thrashing)
    val cardScale by animateFloatAsState(
        targetValue = when {
            isFocused -> 1.032f
            isHovered -> 1.018f
            else -> 1.0f
        },
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 560f),
        label = "pluginRepoScale"
    )
    val cardLiftY by animateFloatAsState(
        targetValue = when {
            isFocused -> -2.8f
            isHovered -> -1.5f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 560f),
        label = "pluginRepoLift"
    )
    val borderWidth = when {
        isFocused -> tokens.focusBorderWidth
        isHovered -> tokens.focusBorderWidth * 0.8f
        isActive -> tokens.selectedBorderWidth
        else -> metrics.hairlineWidth
    }
    val accentBarHeight by animateDpAsState(
        targetValue = when {
            isFocused -> metrics.scaledDp(30f, 22f, 36f)
            isHovered -> metrics.scaledDp(24f, 18f, 28f)
            isActive -> metrics.scaledDp(20f, 15f, 24f)
            else -> metrics.scaledDp(10f, 8f, 14f)
        },
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 560f),
        label = "pluginRepoBarHeight"
    )

    val ownerName = repoSlug.substringBefore('/', "")
    val repoName = repoSlug.substringAfter('/', repoSlug)

    val statusPillText = when {
        isActive && pluginStatus.isSyncing -> "SYNCING"
        isActive && pluginStatus.isInstalled -> "ACTIVE • ${pluginStatus.installedVersion.ifBlank { "READY" }}"
        isActive -> "ACTIVE"
        isOfficial -> "OFFICIAL"
        else -> "CUSTOM"
    }
    val statusPillBg = when {
        isActive && pluginStatus.isSyncing -> Color(0xFFF59E0B)
        isActive -> palette.accent
        isHighlighted -> Color.White.copy(alpha = 0.90f)
        else -> Color(0x33FFFFFF)
    }
    val statusPillFg = if (isActive || isHighlighted) Color.Black else palette.textSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isFocused) 8f else if (isHovered) 5f else if (isActive) 2f else 0f),
        horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Primary 60fps TV D-Pad & Hover animated repository card
        Row(
            modifier = Modifier
                .weight(1f)
                .testTag("plugin_repo_card_${repoSlug.replace('/', '_')}")
                .graphicsLayer {
                    scaleX = cardScale
                    scaleY = cardScale
                    translationY = cardLiftY
                    shape = cardShape
                    clip = true
                }
                .background(
                    brush = palette.glossyCardBrush(focused = isHighlighted, selected = isActive),
                    shape = cardShape
                )
                .border(
                    width = borderWidth,
                    brush = palette.glossyBorderBrush(focused = isHighlighted, selected = isActive),
                    shape = cardShape
                )
                .hoverable(interactionSource = hoverSource)
                .tvInteractive(
                    onFocusStateChanged = { isFocused = it },
                    onClick = onSelect
                )
                .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
        ) {
            // Animated leading glow accent bar that expands on TV D-Pad focus
            Box(
                modifier = Modifier
                    .width(metrics.scaledDp(3.5f, 2.5f, 4.5f))
                    .height(accentBarHeight)
                    .clip(RoundedCornerShape(99.dp))
                    .background(
                        if (isHighlighted || isActive) {
                            Brush.verticalGradient(listOf(Color.White, palette.accent, palette.secondary))
                        } else {
                            Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x18FFFFFF)))
                        }
                    )
            )

            // Repository icon medallion
            Box(
                modifier = Modifier
                    .size(metrics.badgeSquareSize)
                    .clip(RoundedCornerShape(tokens.radiusMd))
                    .background(
                        if (isHighlighted || isActive) palette.accent.copy(alpha = 0.22f) else Color(0x1EFFFFFF)
                    )
                    .border(
                        width = metrics.hairlineWidth,
                        color = if (isHighlighted || isActive) palette.accent.copy(alpha = 0.6f) else Color(0x26FFFFFF),
                        shape = RoundedCornerShape(tokens.radiusMd)
                    ),
                contentAlignment = Alignment.Center
            ) {
                VectorIcon(
                    type = if (isActive) "CHECK" else "DOWNLOAD",
                    tint = if (isHighlighted || isActive) palette.accent else palette.textSecondary,
                    modifier = Modifier.size(metrics.iconSm)
                )
            }

            // Repo name + owner/slug metadata
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.5f)
            ) {
                Text(
                    text = repoName,
                    color = if (isHighlighted || isActive) Color.White else palette.textPrimary,
                    fontSize = metrics.labelSp,
                    fontWeight = if (isHighlighted || isActive) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isOfficial) "$ownerName/$repoName • Verified Companion Repo" else "$ownerName/$repoName • Custom GitHub Repo",
                    color = if (isHighlighted) palette.textPrimary.copy(alpha = 0.85f) else palette.textMuted,
                    fontSize = metrics.microSp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Status / Active pill badge
            Text(
                text = statusPillText,
                color = statusPillFg,
                fontSize = metrics.microSp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(tokens.radiusSm))
                    .background(statusPillBg)
                    .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs * 0.6f)
            )
        }

        // Separate sibling Remove button for custom repos (zero nested focusables!)
        if (onRemove != null) {
            Box(
                modifier = Modifier
                    .testTag("plugin_repo_remove_${repoSlug.replace('/', '_')}")
                    .tvGlassFocusable(
                        palette = palette,
                        cornerRadius = tokens.radiusMd
                    ) {
                        onRemove()
                    }
                    .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceSm),
                contentAlignment = Alignment.Center
            ) {
                VectorIcon(
                    type = "TRASH",
                    tint = palette.danger,
                    modifier = Modifier.size(metrics.iconSm)
                )
            }
        }
    }
}
