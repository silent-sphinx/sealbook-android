package com.sealbook.app.ui.notes

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.sealbook.app.ui.theme.Control
import com.sealbook.app.ui.theme.Danger
import com.sealbook.app.ui.theme.Elevated
import com.sealbook.app.ui.theme.FontSize
import com.sealbook.app.ui.theme.IconSize
import com.sealbook.app.ui.theme.SealbookTheme
import com.sealbook.app.ui.theme.Space
import com.sealbook.app.ui.theme.TextMuted
import com.sealbook.app.ui.theme.TextPrimary
import kotlin.math.roundToInt

internal enum class BarMenu { STYLE, BLOCKS, ROW, COLUMN, CELL, TABLE }

/** The menus of the editor's bar, of which one can be [open]. */
@Stable
internal class BarMenus {
    var open by mutableStateOf<BarMenu?>(null)
        private set

    /** How much of the page above the bar the open one covers, in pixels. */
    var covers by mutableIntStateOf(0)

    fun toggle(menu: BarMenu) {
        open = menu.takeIf { it != open }
        covers = 0
    }

    fun close() {
        open = null
        covers = 0
    }
}

/** The [button] of one of the bar's [menus], and what the menu holds. */
@Composable
internal fun MenuAnchor(
    own: BarMenu,
    menus: BarMenus,
    width: Dp,
    button: @Composable (toggle: () -> Unit) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val open = menus.open == own
    // A press on the button is one outside the menu too, which closes it before the
    // click arrives. That click must not open it again.
    var pressedAt by remember { mutableLongStateOf(Long.MAX_VALUE) }
    var closedAt by remember { mutableLongStateOf(0L) }
    var top by remember { mutableIntStateOf(0) }
    Box(
        modifier = Modifier
            .onGloballyPositioned { top = it.positionInWindow().y.roundToInt() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    pressedAt = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).uptimeMillis
                    waitForUpOrCancellation(PointerEventPass.Final)
                    pressedAt = Long.MAX_VALUE
                }
            },
    ) {
        button { if (closedAt < pressedAt) menus.toggle(own) }

        val shown = remember { MutableTransitionState(false) }
        shown.targetState = open
        if (shown.currentState || shown.targetState) {
            val density = LocalDensity.current
            val gap = with(density) { MENU_GAP.roundToPx() }
            NoteMenu(
                shown = shown,
                width = width,
                room = with(density) { (top - gap - WindowInsets.statusBars.getTop(this)).toDp() },
                under = false,
                onDismiss = {
                    closedAt = SystemClock.uptimeMillis()
                    menus.close()
                },
                modifier = Modifier.onSizeChanged { if (open) menus.covers = it.height + gap },
                content = content,
            )
        }
    }
    BackHandler(enabled = open, onBack = menus::close)
}

/**
 * The [blocks] to choose from while a `/` is typed on the line this is laid over. It
 * is under that line or over it, wherever the [page] has more room, so that neither
 * the line nor the header is covered.
 */
@Composable
internal fun SlashMenu(
    blocks: List<NoteBlock>,
    /** Where the page is in the window. */
    page: () -> Rect,
    onPick: (NoteBlock) -> Unit,
    onDismiss: () -> Unit,
) {
    var line by remember { mutableStateOf<Rect?>(null) }
    Box(modifier = Modifier.fillMaxSize().onGloballyPositioned { line = Rect(it.positionInWindow(), it.size.toSize()) })
    BackHandler(onBack = onDismiss)

    val at = line ?: return
    val over = at.top - page().top
    val under = page().bottom - at.bottom
    NoteMenu(
        shown = remember { MutableTransitionState(false).apply { targetState = true } },
        width = 280.dp,
        room = (with(LocalDensity.current) { maxOf(over, under).toDp() } - MENU_GAP * 2).coerceIn(SLASH_ROOM),
        under = under >= over,
        onDismiss = onDismiss,
    ) {
        blocks.forEach { block -> BlockAction(block) { onPick(block) } }
    }
}

/** From two blocks, however short the page is, to as many as leave the last cut off, which shows that there are more. */
private val SLASH_ROOM = 112.dp..328.dp

private val MENU_GAP = Space.Sm

@Composable
private fun NoteMenu(
    shown: MutableTransitionState<Boolean>,
    width: Dp,
    /** How tall it can be, past which it scrolls. */
    room: Dp,
    /** Whether it goes under what it belongs to, rather than over it. */
    under: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val gap = with(LocalDensity.current) { MENU_GAP.roundToPx() }
    Popup(
        popupPositionProvider = remember(gap, under) { Beside(gap, under) },
        onDismissRequest = onDismiss,
        // Takes no focus, so the keyboard and cursor stay in the note.
        properties = PopupProperties(focusable = false),
    ) {
        AnimatedVisibility(shown, enter = fadeIn(tween(120)), exit = fadeOut(tween(75))) {
            Surface(shape = MenuDefaults.shape, color = Elevated, shadowElevation = MenuDefaults.ShadowElevation) {
                Column(
                    modifier = modifier
                        .width(width)
                        .heightIn(max = room)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = Space.Sm),
                    content = content,
                )
            }
        }
    }
}

/** Right against what a menu belongs to, which Material's own would cover when the keyboard leaves little room. */
private class Beside(private val gap: Int, private val under: Boolean) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val last = windowSize.width - gap - popupContentSize.width
        val x = if (anchorBounds.left <= last) anchorBounds.left else (anchorBounds.right - popupContentSize.width).takeIf { it >= gap } ?: last
        val y = if (under) anchorBounds.bottom + gap else anchorBounds.top - gap - popupContentSize.height
        return IntOffset(x.coerceAtLeast(gap), y)
    }
}

/** One row of a note menu, sized as the app's other menus are. */
@Composable
internal fun MenuRow(modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier)
            .heightIn(min = Control.TouchTarget)
            .padding(horizontal = Space.Md, vertical = Space.Xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.Md),
        content = content,
    )
}

@Composable
internal fun MenuAction(label: String, icon: ImageVector, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    MenuRow(Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick).alpha(if (enabled) 1f else 0.4f)) {
        Icon(icon, contentDescription = null, tint = if (danger) Danger else TextMuted, modifier = Modifier.size(IconSize.Md))
        Text(label, color = if (danger) Danger else TextPrimary, fontSize = FontSize.Body)
    }
}

@Composable
internal fun BlockAction(block: NoteBlock, enabled: Boolean = true, onClick: () -> Unit) {
    MenuRow(Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick).alpha(if (enabled) 1f else 0.4f)) {
        if (block.icon != null) {
            Icon(block.icon, contentDescription = null, tint = TextMuted, modifier = Modifier.size(IconSize.Md))
        } else {
            Text(
                block.glyph,
                color = TextMuted,
                fontSize = FontSize.Small,
                fontWeight = FontWeight.SemiBold,
                // As wide as an icon, whatever size the text is.
                modifier = Modifier.width(IconSize.Md).wrapContentWidth(unbounded = true),
            )
        }
        Column {
            Text(block.label, color = TextPrimary, fontSize = FontSize.Body)
            Text(block.hint, color = TextMuted, fontSize = FontSize.Caption)
        }
    }
}

/** Names the choices in the row under it. */
@Composable
internal fun MenuCaption(text: String) {
    Text(
        text,
        color = TextMuted,
        fontSize = FontSize.Caption,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = Space.Md, end = Space.Md, top = 6.dp),
    )
}

@Composable
internal fun MenuDivider() {
    HorizontalDivider(thickness = 1.dp, color = SealbookTheme.colors.divider, modifier = Modifier.padding(vertical = 6.dp))
}

/** The fill of a button on the bar, or of a choice in its menus, which shows while it is lit. */
@Composable
internal fun litFill(lit: Boolean, off: Color = Color.Transparent): Color = if (lit) SealbookTheme.colors.accentSoft else off
