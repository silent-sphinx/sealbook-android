package com.sealbook.app.ui.auth

import androidx.compose.foundation.Image
import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sealbook.app.R
import com.sealbook.app.ui.theme.*

/** Desktop's `accent-alt` and `accent-warm`: the accent turned round the colour wheel. */
private fun shiftHue(color: Color, degrees: Float, saturation: Float = 1f): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    hsv[0] = (hsv[0] + degrees) % 360f
    hsv[1] = (hsv[1] * saturation).coerceIn(0f, 1f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/** An angle that turns once every [periodMs], for slow drifting motion with no seam. */
@Composable
private fun InfiniteTransition.turn(periodMs: Int): State<Float> =
    animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(periodMs, easing = LinearEasing)), label = "turn")

/**
 * The pre-sign-in screens' backdrop, after desktop's auth hero: three soft glows
 * in the accent and its neighbouring hues, drifting slowly near the top.
 */
@Composable
fun Modifier.accentBackdrop(): Modifier {
    val colors = SealbookTheme.colors
    val dark = colors.isDark
    val accent = colors.accent
    val alt = shiftHue(accent, 38f)
    val warm = shiftHue(accent, 310f, saturation = 0.9f)
    val drift = rememberInfiniteTransition(label = "backdrop")
    val a by drift.turn(33_000)
    val b by drift.turn(45_000)
    val c by drift.turn(60_000)
    return this
        .background(colors.background)
        .drawBehind {
            fun orb(tint: Color, alpha: Float, x: Float, y: Float, radius: Float) {
                val center = Offset(size.width * x, size.height * y)
                drawCircle(
                    Brush.radialGradient(listOf(tint.copy(alpha = alpha), Color.Transparent), center, size.width * radius),
                    radius = size.width * radius,
                    center = center,
                )
            }
            orb(accent, if (dark) 0.30f else 0.22f, 0.22f + 0.12f * sin(a), 0.12f + 0.05f * cos(b), 0.62f)
            orb(alt, if (dark) 0.24f else 0.18f, 0.88f + 0.10f * cos(c), 0.22f + 0.05f * sin(a), 0.55f)
            orb(warm, if (dark) 0.18f else 0.14f, 0.40f + 0.15f * sin(b), 0.36f + 0.04f * cos(c), 0.50f)
        }
}

/** The ink the seal is drawn in: near white on dark, the text colour on light. */
@Composable
private fun sealInk(): Color = if (SealbookTheme.colors.isDark) Color(0xFFF4F5F8) else TextPrimary

/** The seal logo, tinted so it shows on either theme. */
@Composable
fun SealMark(size: Dp, modifier: Modifier = Modifier, contentDescription: String? = null) {
    Image(
        painter = painterResource(R.drawable.ic_sealbook_logo),
        contentDescription = contentDescription,
        colorFilter = ColorFilter.tint(sealInk()),
        modifier = modifier.size(size),
    )
}

/**
 * Desktop's seal: a frosted disc that breathes, with rings pulsing out from it.
 * [haloSize] is the space it takes in the layout; the rings spread past it.
 */
@Composable
fun LogoHalo(haloSize: Dp, logoSize: Dp) {
    val ink = sealInk()
    val dark = SealbookTheme.colors.isDark
    val pulse = rememberInfiniteTransition(label = "seal")
    val phase by pulse.animateFloat(0f, 1f, infiniteRepeatable(tween(4_500, easing = LinearEasing)), label = "phase")
    val disc = haloSize * 0.78f
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(haloSize)
            .drawBehind {
                val base = disc.toPx()
                for (i in 0 until 3) {
                    val p = (phase + i / 3f) % 1f
                    drawCircle(
                        color = ink.copy(alpha = (1f - p) * 0.22f),
                        radius = (base + p * base * 1.1f) / 2,
                        style = Stroke(1.5.dp.toPx()),
                    )
                }
            },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(disc)
                .graphicsLayer {
                    val scale = 1f + 0.03f * sin(phase * 2 * PI.toFloat())
                    scaleX = scale
                    scaleY = scale
                }
                .shadow(28.dp, CircleShape, ambientColor = Accent, spotColor = Accent.copy(alpha = 0.45f))
                .clip(CircleShape)
                .background(if (dark) ink.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.6f))
                .border(1.dp, ink.copy(alpha = 0.18f), CircleShape),
        ) {
            SealMark(size = logoSize * 0.6f, contentDescription = "Sealbook logo")
        }
    }
}

@Composable
fun authFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AccentDim,
    unfocusedBorderColor = DividerStrong,
    focusedContainerColor = Background,
    unfocusedContainerColor = Background,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedLabelColor = Accent,
    unfocusedLabelColor = TextMuted,
    focusedLeadingIconColor = Accent,
    unfocusedLeadingIconColor = TextMuted,
    focusedTrailingIconColor = TextMuted,
    unfocusedTrailingIconColor = TextMuted,
)

@Composable
fun AuthErrorBanner(message: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(Radius.Md)
            .background(Danger.copy(alpha = 0.10f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = Danger, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(10.dp))
        Text(message, color = Danger, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    imeAction: ImeAction,
    onAction: () -> Unit = {},
    isError: Boolean = false,
    supportingText: String? = null,
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = if (visible) "Hide password" else "Show password",
                )
            }
        },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        keyboardActions = KeyboardActions(onGo = { onAction() }),
        isError = isError,
        supportingText = supportingText?.let { { Text(it) } },
        singleLine = true,
        shape = Radius.Lg,
        modifier = Modifier.fillMaxWidth(),
        colors = authFieldColors(),
    )
}

@Composable
fun PrimaryButton(text: String, enabled: Boolean, loading: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Background),
        shape = Radius.Lg,
        modifier = Modifier.fillMaxWidth().height(50.dp)
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Background, strokeWidth = 2.dp)
        } else {
            Text(text, fontWeight = FontWeight.SemiBold, fontSize = FontSize.Title)
        }
    }
}
