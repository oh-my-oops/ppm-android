package dev.ohmyoops.ppm.app.ui.osexplorer

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndSelectAll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.PpmTextField
import dev.ohmyoops.ppm.client.FsStat
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.HostPlace
import dev.ohmyoops.ppm.state.osexplorer.ExplorerSession
import dev.ohmyoops.ppm.state.osexplorer.ExplorerSessionState
import dev.ohmyoops.ppm.state.osexplorer.goTyped
import dev.ohmyoops.ppm.state.osexplorer.hostFolderName
import kotlinx.coroutines.launch

/** The phone sheet's chip height (`MOBILE_EXPLORER_CHIP`, `TEXT_CONTROL_HEIGHT` below `md`). */
internal val PHONE_EXPLORER_CHIP_HEIGHT = 26.dp

/** The app's small round icon button below `md` (`PHONE_ICON_CONTROL_SIZE`). */
private val PHONE_ICON_BUTTON = 22.dp

/**
 * `MobileExplorerTopBar` (ba6407790): the folder's name, which turns into a path field on a tap,
 * the close button, and under them the path as a row of chips, one per folder on the way. Every
 * frequent action stays in the bottom toolbar; going to a path is the exception, since the field
 * is where the path is shown and a pasted path is the fastest way to a deep folder a phone has.
 * The close button stays: a sheet that fills the screen has no backdrop to tap. [stat] reads a
 * typed path on the host; with none the name is not editable.
 */
@Composable
internal fun HostPhoneTopBar(session: ExplorerSession, state: ExplorerSessionState, stat: (suspend (String) -> FsStat)?, onClose: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf(false) }
    val draft = rememberTextFieldState(state.path)
    val focus = remember { FocusRequester() }
    LaunchedEffect(state.path, editing) { if (!editing) draft.setTextAndSelectAll(state.path) }
    LaunchedEffect(editing) {
        if (!editing) return@LaunchedEffect
        // Selected whole, so a paste replaces the path rather than landing inside it.
        draft.setTextAndSelectAll(draft.text.toString())
        runCatching { focus.requestFocus() }
    }
    LaunchedEffect(draft) { snapshotFlow { draft.text.toString() }.collect { error = null } }
    fun stop() { editing = false; error = null; draft.setTextAndSelectAll(state.path) }
    fun go() {
        val read = stat ?: return
        if (pending) return
        pending = true
        scope.launch {
            try {
                val answer = session.goTyped(draft.text.toString(), read)
                if (answer != null) error = answer else { editing = false; error = null }
            } finally {
                pending = false
            }
        }
    }
    val crumbs = state.directory?.breadcrumbs.orEmpty()
    Column(Modifier.fillMaxWidth().cssBorder(tokens.border.color, sides = CssSides.Bottom)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (editing) {
                val shape = RoundedCornerShape(6.dp)
                Box(
                    Modifier
                        .weight(1f)
                        .height(32.dp)
                        .background(tokens.panel.color, shape)
                        .cssBorder((if (error != null) tokens.error else tokens.border).color, shape)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    PpmTextField(
                        draft,
                        "",
                        Modifier.fillMaxWidth().testTag("explorer-path-field").onPreviewKeyEvent {
                            if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) { stop(); true } else false
                        },
                        style = ppmText(16f, kind = FontKind.MONO, lineHeight = 24f),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                        onKeyboardAction = { go() },
                        focusRequester = focus,
                    )
                }
                IconButton(ProductIcon.ArrowRight, "Go to path", enabled = !pending, tag = "explorer-path-go") { go() }
                IconButton(ProductIcon.X, "Cancel editing the path", tag = "explorer-path-cancel") { stop() }
            } else {
                Row(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .ppmClickable(enabled = stat != null, pressedColor = tokens.panel2.color, onClickLabel = "Edit path: ${state.path}") { editing = true }
                        .padding(vertical = 4.dp)
                        .testTag("explorer-path-title"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BasicText(
                        hostFolderName(state.path, crumbs),
                        Modifier.weight(1f, fill = false),
                        style = ppmText(15f, FontWeight.SemiBold, lineHeight = 22.5f).copy(color = tokens.text.color),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (stat != null) PpmIcon(ProductIcon.PencilLine, 14.dp, tokens.text3.color)
                }
                IconButton(ProductIcon.X, "Close file explorer", onClick = onClose)
            }
        }
        val shown = error
        if (editing && shown != null) {
            BasicText(
                shown,
                Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp).testTag("explorer-path-error"),
                style = ppmText(12f, lineHeight = 16f).copy(color = tokens.error.color),
            )
        }
        HostPathBreadcrumb(crumbs) { session.go(it) }
    }
}

@Composable
private fun IconButton(icon: ProductIcon, label: String, enabled: Boolean = true, tag: String? = null, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    Box(
        Modifier
            .size(PHONE_ICON_BUTTON)
            .alpha(if (enabled) 1f else 0.5f)
            .clip(CircleShape)
            .semantics { contentDescription = label }
            .ppmClickable(enabled = enabled, pressedColor = tokens.panel2.color, shape = CircleShape, onClickLabel = label, onClick = onClick)
            .let { if (tag != null) it.testTag(tag) else it },
        contentAlignment = Alignment.Center,
    ) { PpmIcon(icon, 16.dp, tokens.text2.color) }
}

/**
 * `MobilePathBreadcrumb`: the path as a row of chips, one per folder from the root (or `~`) down to
 * the folder on screen, scrolling sideways and brought to its end, where the folder on screen is,
 * each time the folder changes. The segments are the server's, as on a tablet.
 */
@Composable
internal fun HostPathBreadcrumb(crumbs: List<HostPlace>, onGo: (String) -> Unit) {
    if (crumbs.isEmpty()) return
    val tokens = LocalPpmTokens.current
    val scroll = rememberScrollState()
    val last = crumbs.last().path
    LaunchedEffect(last, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(scroll)
            .padding(start = 8.dp, end = 8.dp, bottom = 6.dp)
            .testTag("explorer-mobile-breadcrumb"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        crumbs.forEachIndexed { index, crumb ->
            if (index > 0) PpmIcon(ProductIcon.ChevronRight, 12.dp, tokens.text3.color)
            val current = index == crumbs.lastIndex
            PhoneExplorerChip(
                active = current,
                activeColor = tokens.accent.color,
                modifier = Modifier.testTag("explorer-crumb-$index"),
                onClick = { onGo(crumb.path) },
            ) {
                BasicText(
                    crumb.name,
                    Modifier.widthIn(max = 160.dp),
                    style = ppmText(11.5f, if (current) FontWeight.Medium else FontWeight.Normal, lineHeight = 17.25f)
                        .copy(color = (if (current) tokens.text else tokens.text2).color),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * `MOBILE_EXPLORER_CHIP`: one chip shape for the phone sheet's two chip rows, the path and the
 * places, at the app's chip height with the footer chips' text and icon sizes: round, `px-2`,
 * the active one outlined in the accent and washed in it.
 */
@Composable
internal fun PhoneExplorerChip(
    active: Boolean,
    activeColor: Color,
    modifier: Modifier = Modifier,
    label: String? = null,
    height: Dp = PHONE_EXPLORER_CHIP_HEIGHT,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    Row(
        modifier
            .height(height)
            .clip(CircleShape)
            .background(if (active) tokens.accentWash.color else Color.Transparent, CircleShape)
            .ppmClickable(pressedColor = tokens.panel2.color, shape = CircleShape, onClickLabel = label, onClick = onClick)
            .cssBorder(if (active) activeColor else tokens.border.color, CircleShape)
            .padding(horizontal = 8.dp)
            .semantics { selected = active },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) { content() }
}
