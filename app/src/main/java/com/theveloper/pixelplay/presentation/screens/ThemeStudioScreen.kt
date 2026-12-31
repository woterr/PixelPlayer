package com.theveloper.pixelplay.presentation.screens

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.links.AppLinks
import com.theveloper.pixelplay.data.links.ShareLink
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.data.preferences.CoverShape
import com.theveloper.pixelplay.data.preferences.DesignTheme
import com.theveloper.pixelplay.data.preferences.MotionStyle
import com.theveloper.pixelplay.data.preferences.ThemePreset
import com.theveloper.pixelplay.presentation.components.MiniPlayerHeight
import com.theveloper.pixelplay.presentation.components.links.LinkShareSheet
import com.theveloper.pixelplay.presentation.viewmodel.DesignViewModel
import com.theveloper.pixelplay.ui.effects.Ripples
import com.theveloper.pixelplay.ui.effects.shape
import com.theveloper.pixelplay.ui.theme.AppDesign
import com.theveloper.pixelplay.ui.theme.appFont
import com.theveloper.pixelplay.ui.theme.appTypography
import com.theveloper.pixelplay.ui.theme.fontAxes
import com.theveloper.pixelplay.ui.theme.motionScheme
import com.theveloper.pixelplay.ui.theme.rememberColorScheme
import kotlin.math.roundToInt

private val SEEDS = listOf(
    0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047, 0xFF00897B, 0xFF1E88E5, 0xFF5E35B1, 0xFFD81B60, 0xFF795548,
).map { it.toInt() }

private val READY_MADE = listOf(
    "Candy" to DesignTheme(seed = 0xFFEC407A.toInt(), palette = AlbumArtPaletteStyle.VIBRANT, corners = 1.6f, motion = MotionStyle.BOUNCY, cover = CoverShape.FLOWER),
    "Midnight" to DesignTheme(seed = 0xFF5C6BC0.toInt(), pureBlack = true, corners = 1.2f),
    "Paper" to DesignTheme(seed = 0xFF8D6E63.toInt(), palette = AlbumArtPaletteStyle.NEUTRAL, corners = 0.4f, motion = MotionStyle.CALM, fontRoundness = 0),
    "Forest" to DesignTheme(seed = 0xFF2E7D32.toInt(), palette = AlbumArtPaletteStyle.FIDELITY, cover = CoverShape.CLOVER),
    "Poster" to DesignTheme(palette = AlbumArtPaletteStyle.MONOCHROME, contrast = 0.5f, corners = 0f, fontWeight = 200, fontWidth = 125, fontRoundness = 0, cover = CoverShape.SQUARE),
)

/** Changes the look of the whole app. [sharedCode] is a theme someone sent, applied only after asking. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ThemeStudioScreen(sharedCode: String?, onBack: () -> Unit, viewModel: DesignViewModel = hiltViewModel()) {
    val saved = AppDesign.theme
    // What the sliders show while they move. The app itself follows when they are let go.
    var draft by remember { mutableStateOf(saved) }
    LaunchedEffect(saved) { draft = saved }
    fun apply(theme: DesignTheme) {
        draft = theme
        viewModel.setTheme(theme)
    }

    val presets by viewModel.presets.collectAsStateWithLifecycle()
    var sharing by remember { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var received by rememberSaveable(sharedCode) { mutableStateOf(sharedCode) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.studio_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back))
                    }
                },
                actions = {
                    IconButton(onClick = { apply(DesignTheme()) }, enabled = saved != DesignTheme()) {
                        Icon(Icons.Rounded.Refresh, stringResource(R.string.studio_reset))
                    }
                    IconButton(onClick = { sharing = true }) {
                        Icon(Icons.Rounded.Share, stringResource(R.string.studio_share))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(top = padding.calculateTopPadding())) {
            Preview(draft, Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp))
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = MiniPlayerHeight + 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                ),
            ) {
                item(key = "presets") {
                    Part(R.string.studio_presets) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            READY_MADE.forEach { (name, theme) ->
                                FilterChip(selected = saved == theme, onClick = { apply(theme) }, label = { Text(name) })
                            }
                            presets.forEach { preset -> PresetChip(preset, saved == preset.theme, ::apply, viewModel::removePreset) }
                            AssistChip(
                                onClick = { naming = true },
                                label = { Text(stringResource(R.string.studio_preset_save)) },
                                leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)) },
                            )
                        }
                    }
                }
                item(key = "colors") {
                    Part(R.string.studio_colors) {
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Swatch(MaterialTheme.colorScheme.surfaceContainerHighest, draft.seed == null, stringResource(R.string.studio_wallpaper), Icons.Rounded.Wallpaper) {
                                apply(draft.copy(seed = null))
                            }
                            SEEDS.forEach { seed ->
                                Swatch(Color(seed), draft.seed == seed, "#%06X".format(seed and 0xFFFFFF)) { apply(draft.copy(seed = seed)) }
                            }
                        }
                        HueSlider(draft.seed, onMove = { draft = draft.copy(seed = it) }, onDone = { apply(draft) })
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AlbumArtPaletteStyle.entries.forEach { style ->
                                FilterChip(
                                    selected = draft.palette == style,
                                    onClick = { apply(draft.copy(palette = style)) },
                                    label = { Text(albumArtPaletteStyleLabel(style)) },
                                )
                            }
                        }
                        Range(
                            R.string.studio_contrast, "${(draft.contrast * 100).roundToInt()}%", draft.contrast, 0f..1f,
                            steps = DesignTheme.CONTRAST_STEPS - 1,
                            onMove = { draft = draft.copy(contrast = DesignTheme.steppedContrast(it)) },
                            onDone = { apply(draft) },
                        )
                    }
                    SwitchSettingItem(
                        title = stringResource(R.string.studio_black),
                        subtitle = stringResource(R.string.studio_black_text),
                        checked = draft.pureBlack,
                        onCheckedChange = { apply(draft.copy(pureBlack = it)) },
                    )
                }
                item(key = "shape") {
                    Part(R.string.studio_shape) {
                        Range(
                            R.string.studio_corners,
                            when (draft.corners) {
                                0f -> stringResource(R.string.studio_sharp)
                                2f -> stringResource(R.string.studio_round)
                                else -> "${(draft.corners * 100).roundToInt()}%"
                            },
                            draft.corners, DesignTheme.CORNERS, steps = 19,
                            onMove = { draft = draft.copy(corners = (it * 10).roundToInt() / 10f) },
                            onDone = { apply(draft) },
                        )
                        Text(stringResource(R.string.studio_covers), style = MaterialTheme.typography.titleSmall)
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CoverShape.entries.forEach { cover ->
                                CoverChoice(cover, draft.cover == cover) { apply(draft.copy(cover = cover)) }
                            }
                        }
                    }
                }
                item(key = "motion") {
                    Part(R.string.studio_motion) {
                        MotionStyle.entries.forEach { style ->
                            MotionChoice(style, draft.motion == style) { apply(draft.copy(motion = style)) }
                        }
                    }
                }
                item(key = "font") {
                    Part(R.string.studio_font) {
                        Range(
                            R.string.studio_font_weight, "%+d".format(draft.fontWeight), draft.fontWeight.toFloat(),
                            DesignTheme.WEIGHT.toFloats(), steps = 9,
                            onMove = { draft = draft.copy(fontWeight = (it / 50).roundToInt() * 50) },
                            onDone = { apply(draft) },
                        )
                        Range(
                            R.string.studio_font_width, "${draft.fontWidth}%", draft.fontWidth.toFloat(),
                            DesignTheme.WIDTH.toFloats(), steps = 10,
                            onMove = { draft = draft.copy(fontWidth = (it / 5).roundToInt() * 5) },
                            onDone = { apply(draft) },
                        )
                        Range(
                            R.string.studio_font_roundness, "${draft.fontRoundness}%", draft.fontRoundness.toFloat(),
                            DesignTheme.ROUNDNESS.toFloats(), steps = 9,
                            onMove = { draft = draft.copy(fontRoundness = (it / 10).roundToInt() * 10) },
                            onDone = { apply(draft) },
                        )
                    }
                }
            }
        }
    }

    if (sharing) {
        LinkShareSheet(
            ShareLink(
                title = stringResource(R.string.studio_share_text),
                subtitle = "",
                artworkUrl = null,
                appLink = AppLinks.theme(saved),
            ),
            onDismiss = { sharing = false },
        )
    }
    if (naming) {
        NameDialog(
            onSave = { name ->
                naming = false
                viewModel.savePreset(name, saved)
            },
            onDismiss = { naming = false },
        )
    }
    DesignTheme.decode(received)?.let { theme ->
        AlertDialog(
            onDismissRequest = { received = null },
            title = { Text(stringResource(R.string.studio_received_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Preview(theme)
                    Text(stringResource(R.string.studio_received_text))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        received = null
                        apply(theme)
                        Ripples.start()
                    }
                ) { Text(stringResource(R.string.studio_received_use)) }
            },
            dismissButton = { TextButton(onClick = { received = null }) { Text(stringResource(R.string.studio_cancel)) } },
        )
    }
}

private fun IntRange.toFloats() = first.toFloat()..last.toFloat()

/** A small player drawn with [theme], whatever the rest of the app looks like. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Preview(theme: DesignTheme, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val axes = theme.fontAxes
    MaterialTheme(
        colorScheme = rememberColorScheme(theme, dark),
        motionScheme = MaterialTheme.motionScheme,
        shapes = MaterialTheme.shapes,
        typography = remember(axes) { appTypography(appFont(axes), boldHeadings = false) },
    ) {
        val scheme = MaterialTheme.colorScheme
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp * theme.corners),
            color = scheme.surfaceContainerHigh,
            contentColor = scheme.onSurface,
        ) {
            Row(
                Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(theme.cover.shape() ?: RoundedCornerShape(10.dp * theme.corners))
                        .background(Brush.linearGradient(listOf(scheme.primary, scheme.tertiary))),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = scheme.onPrimary) }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.studio_preview_title), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    Text(
                        stringResource(R.string.studio_preview_artist),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Box(
                    Modifier
                        .size(44.dp)
                        .background(scheme.primary, RoundedCornerShape(14.dp * theme.corners)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Pause, contentDescription = null, tint = scheme.onPrimary) }
            }
        }
    }
}

@Composable
private fun Part(@StringRes title: Int, content: @Composable () -> Unit) {
    SettingsSubsection(title = stringResource(title), addBottomSpace = false) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { content() }
        }
    }
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun PresetChip(preset: ThemePreset, selected: Boolean, onUse: (DesignTheme) -> Unit, onRemove: (String) -> Unit) {
    InputChip(
        selected = selected,
        onClick = { onUse(preset.theme) },
        label = { Text(preset.name) },
        trailingIcon = {
            Icon(
                Icons.Rounded.Close,
                contentDescription = stringResource(R.string.studio_preset_delete, preset.name),
                modifier = Modifier
                    .size(InputChipDefaults.IconSize)
                    .clickable { onRemove(preset.name) },
            )
        },
    )
}

@Composable
private fun Swatch(color: Color, selected: Boolean, label: String, icon: ImageVector? = null, onClick: () -> Unit) {
    val corner by animateDpAsState(if (selected) 14.dp else 24.dp, label = "swatch")
    Box(
        Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(corner))
            .background(color)
            .then(
                if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(corner)) else Modifier
            )
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics {
                contentDescription = label
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        val shown = icon ?: Icons.Rounded.Check.takeIf { selected } ?: return@Box
        Icon(shown, null, tint = if (color.luminance() > 0.5f) Color.Black else Color.White)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HueSlider(seed: Int?, onMove: (Int) -> Unit, onDone: () -> Unit) {
    var hue by remember(seed) {
        val hsv = FloatArray(3)
        if (seed != null) android.graphics.Color.colorToHSV(seed, hsv)
        mutableFloatStateOf(hsv[0])
    }
    Column {
        Text(stringResource(R.string.studio_own_color), style = MaterialTheme.typography.titleSmall)
        Slider(
            value = hue,
            onValueChange = {
                hue = it
                onMove(android.graphics.Color.HSVToColor(floatArrayOf(it, 0.75f, 0.85f)))
            },
            onValueChangeFinished = onDone,
            valueRange = 0f..359f,
            track = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(16.dp)
                        .background(Brush.horizontalGradient(List(13) { Color.hsv(it * 29.9f, 0.75f, 0.85f) }), CircleShape)
                )
            },
        )
    }
}

@Composable
private fun Range(
    @StringRes title: Int,
    shown: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onMove: (Float) -> Unit,
    onDone: () -> Unit,
) {
    Column {
        Row {
            Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(shown, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        val name = stringResource(title)
        Slider(
            value = value,
            onValueChange = onMove,
            onValueChangeFinished = onDone,
            valueRange = range,
            steps = steps,
            modifier = Modifier.semantics { contentDescription = name },
        )
    }
}

@Composable
private fun CoverChoice(cover: CoverShape, selected: Boolean, onClick: () -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Column(
        Modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) { this.selected = selected }
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(48.dp)
                .background(color, cover.shape() ?: RoundedCornerShape(10.dp))
        )
        Text(
            stringResource(cover.label),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val CoverShape.label: Int
    get() = when (this) {
        CoverShape.DEFAULT -> R.string.cover_default
        CoverShape.CIRCLE -> R.string.cover_circle
        CoverShape.SQUARE -> R.string.cover_square
        CoverShape.COOKIE -> R.string.cover_cookie
        CoverShape.CLOVER -> R.string.cover_clover
        CoverShape.FLOWER -> R.string.cover_flower
        CoverShape.SUNNY -> R.string.cover_sunny
        CoverShape.PUFFY -> R.string.cover_puffy
        CoverShape.GEM -> R.string.cover_gem
        CoverShape.HEART -> R.string.cover_heart
    }

/** Shows its motion on itself: the ball runs over when it is picked. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MotionChoice(style: MotionStyle, selected: Boolean, onClick: () -> Unit) {
    val travel by animateDpAsState(
        targetValue = if (selected) 72.dp else 0.dp,
        animationSpec = remember(style) { motionScheme(style).slowSpatialSpec() },
        label = "motionDemo",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(
                when (style) {
                    MotionStyle.CALM -> R.string.studio_motion_calm
                    MotionStyle.EXPRESSIVE -> R.string.studio_motion_expressive
                    MotionStyle.BOUNCY -> R.string.studio_motion_bouncy
                }
            ),
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (selected) FontWeight.Bold else null,
        )
        Box(Modifier.size(width = 112.dp, height = 24.dp)) {
            Box(
                Modifier
                    .offset { androidx.compose.ui.unit.IntOffset(travel.roundToPx(), 0) }
                    .size(24.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
            )
        }
    }
}

@Composable
private fun NameDialog(onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.studio_preset_save)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(30) },
                label = { Text(stringResource(R.string.studio_preset_name)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.studio_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.studio_cancel)) } },
    )
}
