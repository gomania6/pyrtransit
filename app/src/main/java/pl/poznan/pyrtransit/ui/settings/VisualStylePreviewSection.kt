package pl.poznan.pyrtransit.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.poznan.pyrtransit.domain.model.AppVisualStyle
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant
import pl.poznan.pyrtransit.ui.components.GlassScreen
import pl.poznan.pyrtransit.ui.components.frostedWallpaper
import pl.poznan.pyrtransit.ui.components.glassNavLens
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import pl.poznan.pyrtransit.ui.designsystem.PyrCard
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.visualStyleLiquidGlassBadge
import pl.poznan.pyrtransit.ui.localization.visualStyleLiquidGlassDesc
import pl.poznan.pyrtransit.ui.localization.visualStyleLiquidGlassTitle
import pl.poznan.pyrtransit.ui.localization.visualStyleOriginalBadge
import pl.poznan.pyrtransit.ui.localization.visualStyleOriginalDesc
import pl.poznan.pyrtransit.ui.localization.visualStyleOriginalTitle
import pl.poznan.pyrtransit.ui.localization.visualStyleSectionTitle
import pl.poznan.pyrtransit.ui.localization.visualStyleBimbaBusBadge
import pl.poznan.pyrtransit.ui.localization.visualStyleBimbaBusDesc
import pl.poznan.pyrtransit.ui.localization.visualStyleBimbaBusTitle
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanGreenDark
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanGreenLight
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanOnYellow
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanYellow
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme

@Composable
internal fun VisualStyleSelectorSection(
    selectedStyle: AppVisualStyle,
    onSelectStyle: (AppVisualStyle) -> Unit
) {
    val s = LocalStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(s.visualStyleSectionTitle)
        VisualStylePreviewCard(
            style = AppVisualStyle.ORIGINAL,
            title = s.visualStyleOriginalTitle,
            badge = s.visualStyleOriginalBadge,
            description = s.visualStyleOriginalDesc,
            selected = selectedStyle == AppVisualStyle.ORIGINAL,
            onClick = { onSelectStyle(AppVisualStyle.ORIGINAL) },
            modifier = Modifier.fillMaxWidth()
        )
        VisualStylePreviewCard(
            style = AppVisualStyle.LIQUID_GLASS,
            title = s.visualStyleLiquidGlassTitle,
            badge = s.visualStyleLiquidGlassBadge,
            description = s.visualStyleLiquidGlassDesc,
            selected = selectedStyle == AppVisualStyle.LIQUID_GLASS,
            onClick = { onSelectStyle(AppVisualStyle.LIQUID_GLASS) },
            modifier = Modifier.fillMaxWidth()
        )
        VisualStylePreviewCard(
            style = AppVisualStyle.BIMBA_BUS,
            title = s.visualStyleBimbaBusTitle,
            badge = s.visualStyleBimbaBusBadge,
            description = s.visualStyleBimbaBusDesc,
            selected = selectedStyle == AppVisualStyle.BIMBA_BUS,
            onClick = { onSelectStyle(AppVisualStyle.BIMBA_BUS) },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VisualStylePreviewCard(
    style: AppVisualStyle,
    title: String,
    badge: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isGlass = isLiquidGlassTheme
    val activeBorder = if (selected) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    GlassSurface(
        onClick = onClick,
        modifier = modifier,
        originalShape = RoundedCornerShape(18.dp),
        glassShape = RoundedCornerShape(24.dp),
        originalColor = MaterialTheme.colorScheme.surface,
        originalBorder = activeBorder,
        variant = if (selected) GlassSurfaceVariant.ELEVATED else GlassSurfaceVariant.STANDARD,
        glassAccentColor = if (selected) MaterialTheme.colorScheme.primary else null,
        glassBorderWidth = if (selected) 2.dp else 1.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(108.dp)
                    .height(76.dp)
                    .clip(RoundedCornerShape(if (isGlass) 15.dp else 11.dp))
            ) {
                when (style) {
                    AppVisualStyle.ORIGINAL -> OriginalStyleMiniPreview(modifier = Modifier.fillMaxSize())
                    AppVisualStyle.LIQUID_GLASS -> LiquidGlassStyleMiniPreview(modifier = Modifier.fillMaxSize())
                    AppVisualStyle.BIMBA_BUS -> BimbaBusStyleMiniPreview(modifier = Modifier.fillMaxSize())
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        Surface(
                            modifier = Modifier.align(Alignment.CenterVertically),
                            shape = RoundedCornerShape(50),
                            color = when {
                                style == AppVisualStyle.BIMBA_BUS && selected -> ZtmPoznanYellow
                                selected -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Text(
                                text = badge,
                                fontSize = 10.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    style == AppVisualStyle.BIMBA_BUS && selected -> ZtmPoznanOnYellow
                                    selected -> MaterialTheme.colorScheme.onPrimaryContainer
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (selected) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun OriginalStyleMiniPreview(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(Color(0xFF000000))
            .border(0.7.dp, Color(0xFF232A34), RoundedCornerShape(11.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(Color(0xFF111418))
                    .border(0.6.dp, Color(0xFF242B35), RoundedCornerShape(7.dp))
                    .padding(horizontal = 6.dp, vertical = 5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF15803D))
                            .padding(horizontal = 4.dp, vertical = 1.5.dp)
                    ) {
                        Text(
                            text = "14",
                            fontSize = 8.sp,
                            lineHeight = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.5.dp)) {
                        Box(
                            modifier = Modifier
                                .width(42.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0xFFE2E8F0))
                        )
                        Box(
                            modifier = Modifier
                                .width(26.dp)
                                .height(3.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0xFF64748B))
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(15.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFF111418))
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(14.dp)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xFF34D399))
                )
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF475569))
                )
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF475569))
                )
            }
        }
    }
}

@Composable
private fun LiquidGlassStyleMiniPreview(modifier: Modifier = Modifier) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val palette = LocalLiquidGlassPalette.current
    val cardFill = palette.glassSurface
    val cardBorder = Brush.linearGradient(listOf(palette.specularTop, palette.specularMid, palette.specularBottom))
    val titleBarColor = if (isDark) Color(0xF2F5F8FD) else Color(0xDE101929)
    val subBarColor = if (isDark) Color(0xFF4FE3C4) else Color(0xFF0F8C7A)
    val capsuleFill = palette.glassNavCapsule

    GlassScreen(modifier, preview = true) {

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .frostedWallpaper()
                    .background(cardFill)
                    .border(BorderStroke(0.95.dp, cardBorder), RoundedCornerShape(12.dp))
                    .padding(horizontal = 6.dp, vertical = 5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isDark) Color(0x42D8E7FA) else Color(0xD9FFFFFF))
                            .border(
                                0.7.dp,
                                if (isDark) Color(0x80FFFFFF) else Color(0xB8C7D6EA),
                                RoundedCornerShape(6.dp)
                            )
                            .padding(horizontal = 4.dp, vertical = 1.5.dp)
                    ) {
                        Text(
                            text = "703",
                            fontSize = 7.5.sp,
                            lineHeight = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (isDark) Color.White else Color(0xFF101929)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.5.dp)) {
                        Box(
                            modifier = Modifier
                                .width(40.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(titleBarColor)
                        )
                        Box(
                            modifier = Modifier
                                .width(26.dp)
                                .height(3.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(subBarColor)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 3.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(50))
                    .background(capsuleFill)
                    .border(BorderStroke(0.85.dp, cardBorder), RoundedCornerShape(50))
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(22.dp)
                        .height(11.dp)
                        .glassNavLens(RoundedCornerShape(50))
                )
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (isDark) Color(0x94B8C6DC) else Color(0x8A4D5D75))
                )
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (isDark) Color(0x94B8C6DC) else Color(0x8A4D5D75))
                )
            }
        }
    }
}

@Composable
private fun BimbaBusStyleMiniPreview(modifier: Modifier = Modifier) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val bg = if (isDark) Color(0xFF0B120F) else Color(0xFFF3F7F5)
    val cardBg = if (isDark) Color(0xFF141F1B) else Color(0xFFFFFFFF)
    val cardBorder = if (isDark) Color(0xFF243830) else Color(0xFFD0DFD7)
    val linePrimary = if (isDark) Color(0xFFEAF5EF) else Color(0xFF14211B)
    val lineSecondary = if (isDark) Color(0xFF7B988B) else Color(0xFF6B8076)
    val stripeGreen = if (isDark) ZtmPoznanGreenDark else ZtmPoznanGreenLight

    Box(
        modifier = modifier
            .background(bg)
            .border(0.7.dp, cardBorder, RoundedCornerShape(11.dp))
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Фирменная зелёно-жёлтая полоса Moderus Gamma / Solaris сверху
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(
                        Brush.horizontalGradient(
                            0.0f to stripeGreen,
                            0.64f to stripeGreen,
                            0.74f to ZtmPoznanYellow,
                            1.0f to ZtmPoznanYellow
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(7.dp))
                        .background(cardBg)
                        .border(0.6.dp, cardBorder, RoundedCornerShape(7.dp))
                        .padding(horizontal = 5.dp, vertical = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(ZtmPoznanGreenLight)
                                .border(0.8.dp, ZtmPoznanYellow, RoundedCornerShape(4.dp))
                                .padding(horizontal = 4.dp, vertical = 1.5.dp)
                        ) {
                            Text(
                                text = "16",
                                fontSize = 7.5.sp,
                                lineHeight = 9.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(ZtmPoznanYellow)
                                .padding(horizontal = 4.dp, vertical = 1.5.dp)
                        ) {
                            Text(
                                text = "168",
                                fontSize = 7.5.sp,
                                lineHeight = 9.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = ZtmPoznanOnYellow
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.5.dp)) {
                            Box(
                                modifier = Modifier
                                    .width(26.dp)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(linePrimary)
                            )
                            Box(
                                modifier = Modifier
                                    .width(18.dp)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(lineSecondary)
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(
                                Brush.horizontalGradient(
                                    0.0f to stripeGreen,
                                    0.65f to stripeGreen,
                                    0.75f to ZtmPoznanYellow,
                                    1.0f to ZtmPoznanYellow
                                )
                            )
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .background(cardBg)
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(14.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(stripeGreen)
                        )
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(ZtmPoznanYellow)
                        )
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(lineSecondary)
                        )
                    }
                }
            }
        }
    }
}
