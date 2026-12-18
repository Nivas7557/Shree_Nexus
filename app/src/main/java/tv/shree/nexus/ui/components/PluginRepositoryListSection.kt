package tv.shree.nexus.ui.components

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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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

// Kept strictly internal so default maintainer repository details are never exposed in the UI
private const val OFFICIAL_MEDIA_PLUGIN_REPO = "Nivas7557/Shree_Media_Plugins"

/**
 * Dual-mode Plugin Repository selector (`Default` vs `Custom`) with 60fps TV D-Pad & hover motion.
 * Hides the built-in official extension repository under the `Default` tab and allows adding
 * custom GitHub `owner/repo` plugin sources only when the user selects the `Custom` tab.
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

    val isOfficialActive = remember(activeRepo) {
        activeRepo.isBlank() || activeRepo.trim().equals(OFFICIAL_MEDIA_PLUGIN_REPO, ignoreCase = true)
    }

    // Separate explicitly added custom repos from the hidden built-in default repo
    val customRepos = remember(savedRepos, activeRepo) {
        (listOf(activeRepo) + savedRepos)
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.equals(OFFICIAL_MEDIA_PLUGIN_REPO, ignoreCase = true) }
            .distinct()
    }

    // 0 = Default (Managed Built-in Source), 1 = Custom (User-added repositories)
    var selectedTab by remember(isOfficialActive) {
        mutableIntStateOf(if (isOfficialActive) 0 else 1)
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
                        text = "EXTENSION SOURCE (.dex)",
                        color = palette.accent,
                        fontSize = metrics.captionSp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isOfficialActive) "DEFAULT" else "CUSTOM",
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

        // Default vs Custom Source Tab Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
        ) {
            listOf(
                0 to "Default",
                1 to if (customRepos.isEmpty()) "Custom" else "Custom (${customRepos.size})"
            ).forEach { (tabIdx, tabLabel) ->
                val isTabSelected = selectedTab == tabIdx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .testTag(if (tabIdx == 0) "plugin_source_tab_default" else "plugin_source_tab_custom")
                        .tvGlassFocusable(
                            palette = palette,
                            isSelected = isTabSelected,
                            cornerRadius = tokens.radiusMd
                        ) {
                            selectedTab = tabIdx
                            if (tabIdx == 0 && !isOfficialActive) {
                                onSelectRepo(OFFICIAL_MEDIA_PLUGIN_REPO)
                            }
                        }
                        .padding(horizontal = tokens.spaceMd, vertical = tokens.spaceSm),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tabLabel,
                        color = if (isTabSelected) palette.accent else palette.textPrimary,
                        fontSize = metrics.labelSp,
                        fontWeight = if (isTabSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }

        if (selectedTab == 0) {
            // Built-in managed Default source (hides underlying owner/repo slug completely)
            PluginRepositoryListCard(
                title = "Built-in Official Source (Default)",
                subtitle = "Managed YourTube extractor extension • Auto-synced & verified",
                isActive = isOfficialActive,
                pluginStatus = pluginStatus,
                palette = palette,
                badgeIdle = "DEFAULT",
                testTag = "plugin_repo_card_default",
                onSelect = { onSelectRepo(OFFICIAL_MEDIA_PLUGIN_REPO) },
                onRemove = null
            )
        } else {
            // User-configured Custom GitHub repositories
            if (customRepos.isEmpty()) {
                Text(
                    text = "No custom extension repositories added yet. Enter any GitHub owner/repo below to override the default source.",
                    color = palette.textMuted,
                    fontSize = metrics.captionSp
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(tokens.spaceSm)
                ) {
                    customRepos.forEach { repoSlug ->
                        val isActive = repoSlug.equals(activeRepo.trim(), ignoreCase = true)
                        val ownerName = repoSlug.substringBefore('/', "")
                        val repoName = repoSlug.substringAfter('/', repoSlug)
                        PluginRepositoryListCard(
                            title = repoName,
                            subtitle = "$ownerName/$repoName • Custom GitHub Repo",
                            isActive = isActive,
                            pluginStatus = pluginStatus,
                            palette = palette,
                            badgeIdle = "CUSTOM",
                            testTag = "plugin_repo_card_${repoSlug.replace('/', '_')}",
                            onSelect = { onSelectRepo(repoSlug) },
                            onRemove = { onRemoveRepo(repoSlug) }
                        )
                    }
                }
            }

            // Inline Add Custom GitHub Plugin Repository bar (neutral placeholder)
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
                        placeholder = "owner/repository",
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
 * Single 60fps focus-animated Plugin Repository card with luminous D-Pad focus rim, outer glow aura,
 * calm selected styling (clearly distinct from the active D-Pad cursor), and sibling Delete action.
 */
@Composable
private fun PluginRepositoryListCard(
    title: String,
    subtitle: String,
    isActive: Boolean,
    pluginStatus: YourTubePluginStatus,
    palette: NexusPalette,
    badgeIdle: String,
    testTag: String,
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

    val cardScale by animateFloatAsState(
        targetValue = when {
            isFocused -> tokens.focusScaleCard
            isHovered -> 1.022f
            else -> 1.0f
        },
        animationSpec = spring(dampingRatio = 0.84f, stiffness = 520f),
        label = "pluginRepoScale"
    )
    val cardLiftY by animateFloatAsState(
        targetValue = when {
            isFocused -> -3.0f
            isHovered -> -1.6f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.84f, stiffness = 520f),
        label = "pluginRepoLift"
    )
    val glowAlpha by animateFloatAsState(
        targetValue = when {
            isFocused -> 1.0f
            isHovered -> 0.6f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.90f, stiffness = 480f),
        label = "pluginRepoGlow"
    )
    val borderWidth = when {
        isFocused -> tokens.focusBorderWidth
        isHovered -> tokens.focusBorderWidth * 0.85f
        else -> metrics.hairlineWidth
    }
    val accentBarHeight by animateDpAsState(
        targetValue = when {
            isFocused -> metrics.scaledDp(30f, 22f, 36f)
            isHovered -> metrics.scaledDp(24f, 18f, 28f)
            isActive -> metrics.scaledDp(20f, 15f, 24f)
            else -> metrics.scaledDp(10f, 8f, 14f)
        },
        animationSpec = spring(dampingRatio = 0.84f, stiffness = 520f),
        label = "pluginRepoBarHeight"
    )

    val statusPillText = when {
        isActive && pluginStatus.isSyncing -> "SYNCING"
        isActive && pluginStatus.isInstalled -> "ACTIVE • ${pluginStatus.installedVersion.ifBlank { "READY" }}"
        isActive -> "ACTIVE"
        else -> badgeIdle
    }
    val statusPillBg = when {
        isActive && pluginStatus.isSyncing -> Color(0xFFF59E0B)
        isActive -> palette.accent
        isHighlighted -> Color.White.copy(alpha = 0.92f)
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
        Row(
            modifier = Modifier
                .weight(1f)
                .testTag(testTag)
                .graphicsLayer {
                    scaleX = cardScale
                    scaleY = cardScale
                    translationY = cardLiftY
                    shape = cardShape
                    clip = false
                }
                .drawBehind {
                    if (glowAlpha > 0.01f) {
                        val baseCr = tokens.radiusLg.toPx()
                        val spreadOuter = (tokens.focusHaloWidth * 3.6f).toPx()
                        drawRoundRect(
                            color = palette.accent.copy(alpha = 0.055f * glowAlpha),
                            topLeft = Offset(-spreadOuter, -spreadOuter),
                            size = Size(size.width + spreadOuter * 2f, size.height + spreadOuter * 2f),
                            cornerRadius = CornerRadius(baseCr + spreadOuter, baseCr + spreadOuter)
                        )
                        val spreadMid = (tokens.focusHaloWidth * 2.0f).toPx()
                        drawRoundRect(
                            color = palette.accent.copy(alpha = 0.11f * glowAlpha),
                            topLeft = Offset(-spreadMid, -spreadMid),
                            size = Size(size.width + spreadMid * 2f, size.height + spreadMid * 2f),
                            cornerRadius = CornerRadius(baseCr + spreadMid, baseCr + spreadMid)
                        )
                        val spreadInner = (tokens.focusHaloWidth * 0.9f).toPx()
                        drawRoundRect(
                            color = palette.accent.copy(alpha = 0.16f * glowAlpha),
                            topLeft = Offset(-spreadInner, -spreadInner),
                            size = Size(size.width + spreadInner * 2f, size.height + spreadInner * 2f),
                            cornerRadius = CornerRadius(baseCr + spreadInner, baseCr + spreadInner)
                        )
                    }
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
            Box(
                modifier = Modifier
                    .width(metrics.scaledDp(3.5f, 2.5f, 4.5f))
                    .height(accentBarHeight)
                    .clip(RoundedCornerShape(tokens.radiusPill))
                    .background(
                        if (isHighlighted || isActive) {
                            Brush.verticalGradient(listOf(Color.White, palette.accent, palette.secondary))
                        } else {
                            Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x18FFFFFF)))
                        }
                    )
            )

            Box(
                modifier = Modifier
                    .size(metrics.badgeSquareSize)
                    .clip(RoundedCornerShape(tokens.radiusMd))
                    .background(
                        if (isHighlighted) palette.accent.copy(alpha = 0.28f)
                        else if (isActive) palette.accent.copy(alpha = 0.16f)
                        else Color(0x1EFFFFFF)
                    )
                    .border(
                        width = metrics.hairlineWidth,
                        color = if (isHighlighted || isActive) palette.accent.copy(alpha = 0.5f) else Color(0x26FFFFFF),
                        shape = RoundedCornerShape(tokens.radiusMd)
                    ),
                contentAlignment = Alignment.Center
            ) {
                VectorIcon(
                    type = if (isActive) "CHECK" else "DOWNLOAD",
                    tint = if (isHighlighted) Color.White else if (isActive) palette.accent else palette.textSecondary,
                    modifier = Modifier.size(metrics.iconSm)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.5f)
            ) {
                Text(
                    text = title,
                    color = if (isHighlighted) Color.White else if (isActive) palette.accent else palette.textPrimary,
                    fontSize = metrics.labelSp,
                    fontWeight = if (isHighlighted || isActive) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = if (isHighlighted) Color.White.copy(alpha = 0.90f) else palette.textMuted,
                    fontSize = metrics.microSp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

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

        if (onRemove != null) {
            Box(
                modifier = Modifier
                    .testTag("${testTag}_remove")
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
