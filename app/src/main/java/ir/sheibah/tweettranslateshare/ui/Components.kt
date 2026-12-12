package ir.sheibah.tweettranslateshare.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.sheibah.tweettranslateshare.viewmodel.Step
import kotlinx.coroutines.delay

/** Finds the hosting Activity (a Compose LocalContext may be wrapped, e.g. inside a dialog). */
fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Opaque backdrop for every full screen: a solid base with a soft tint on top (never see-through). */
@Composable
fun AppBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(c.background)
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, c.primaryContainer.copy(alpha = 0.32f), Color.Transparent),
                ),
            ),
        content = content,
    )
}

@Composable
fun brandBrush(): Brush {
    val c = MaterialTheme.colorScheme
    return Brush.linearGradient(listOf(c.primary, c.secondary))
}

/** Primary action: gradient pill with a coloured glow and a springy press. */
@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "pressScale",
    )
    val enabledAlpha by animateFloatAsState(if (enabled) 1f else 0.45f, label = "enabledAlpha")
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = enabledAlpha
            }
            .shadow(if (enabled) 10.dp else 0.dp, shape, ambientColor = c.primary, spotColor = c.primary)
            .clip(shape)
            .background(brandBrush())
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
            .heightIn(min = 54.dp)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(text, color = c.onPrimary, style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp))
    }
}

@Composable
fun TonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 52.dp),
        shape = RoundedCornerShape(16.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Raised rounded card with a hairline border and soft shadow. */
@Composable
fun SoftCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = c.surface,
        tonalElevation = 1.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, c.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier
                .animateContentSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** Fades and slides its content in, staggered by [index]. */
@Composable
fun Appear(index: Int = 0, content: @Composable () -> Unit) {
    var visible by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!visible) delay(index * 70L)
        visible = true
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(380)) + slideInVertically(tween(420, easing = FastOutSlowInEasing)) { it / 5 },
    ) {
        content()
    }
}

/** Rounded text field used everywhere. */
@Composable
fun AppField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    supportingText: String? = null,
    singleLine: Boolean = false,
    minLines: Int = 1,
    textStyle: TextStyle = TextStyle(fontSize = 16.sp),
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        supportingText = supportingText?.let { { Text(it) } },
        singleLine = singleLine,
        minLines = minLines,
        textStyle = textStyle,
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
    )
}

/** Gradient tile with a gentle floating motion (home hero). */
@Composable
fun FloatingIconTile(icon: ImageVector, size: Dp = 88.dp) {
    val c = MaterialTheme.colorScheme
    val transition = rememberInfiniteTransition(label = "float")
    val dy by transition.animateFloat(
        initialValue = -4f,
        targetValue = 4f,
        animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "floatY",
    )
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier = Modifier
            .offset(y = dy.dp)
            .size(size)
            .shadow(18.dp, shape, ambientColor = c.primary, spotColor = c.secondary)
            .clip(shape)
            .background(brandBrush()),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(size * 0.46f))
    }
}

/** Waiting animation: a breathing halo around a spinner and a gradient core. */
@Composable
fun PulseLoader(size: Dp = 120.dp) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val haloScale by transition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "haloScale",
    )
    val haloAlpha by transition.animateFloat(
        initialValue = 0.38f,
        targetValue = 0.08f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "haloAlpha",
    )
    val coreScale by transition.animateFloat(
        initialValue = 0.9f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "coreScale",
    )
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = haloScale
                    scaleY = haloScale
                    alpha = haloAlpha
                }
                .background(brandBrush(), CircleShape),
        )
        CircularProgressIndicator(
            modifier = Modifier.size(size * 0.66f),
            strokeWidth = 4.dp,
            strokeCap = StrokeCap.Round,
        )
        Box(
            Modifier
                .size(size * 0.26f)
                .graphicsLayer {
                    scaleX = coreScale
                    scaleY = coreScale
                }
                .clip(CircleShape)
                .background(brandBrush()),
        )
    }
}

/** Three-step progress (fetch, translate, render) with animated state changes. */
@Composable
fun StepTracker(current: Step, includeTranslate: Boolean = true) {
    val all = listOf(
        Step.FETCHING to "دریافت توییت",
        Step.TRANSLATING to "ترجمه",
        Step.RENDERING to "ساخت کارت",
    ).filter { includeTranslate || it.first != Step.TRANSLATING }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        all.forEachIndexed { i, (step, label) ->
            val status = when {
                step.ordinal < current.ordinal -> 2
                step == current -> 1
                else -> 0
            }
            StepChip(index = i + 1, label = label, status = status)
        }
    }
}

/** [status]: 0 = pending, 1 = active, 2 = done. */
@Composable
private fun StepChip(index: Int, label: String, status: Int) {
    val c = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = when (status) {
            2 -> c.primaryContainer
            1 -> c.primary
            else -> c.surfaceVariant
        },
        animationSpec = tween(350),
        label = "chipBg",
    )
    val content by animateColorAsState(
        targetValue = when (status) {
            2 -> c.onPrimaryContainer
            1 -> c.onPrimary
            else -> c.onSurfaceVariant
        },
        animationSpec = tween(350),
        label = "chipFg",
    )
    Row(
        modifier = Modifier
            .animateContentSize()
            .clip(RoundedCornerShape(50))
            .background(container)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when (status) {
            2 -> Icon(Icons.Filled.Check, contentDescription = null, tint = content, modifier = Modifier.size(14.dp))
            1 -> CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = content,
                strokeCap = StrokeCap.Round,
            )
            else -> Text("$index", color = content, style = MaterialTheme.typography.labelMedium)
        }
        Text(label, color = content, style = MaterialTheme.typography.labelMedium)
    }
}
