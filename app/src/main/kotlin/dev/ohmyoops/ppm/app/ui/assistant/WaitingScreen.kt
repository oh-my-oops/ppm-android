package dev.ohmyoops.ppm.app.ui.assistant

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.client.assistantCard
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.string
import dev.ohmyoops.ppm.state.assistant.isUnreadCard
import dev.ohmyoops.ppm.state.assistant.isWaitingCard
import dev.ohmyoops.ppm.state.assistant.WaitingKind
import dev.ohmyoops.ppm.state.assistant.WaitingLayout
import dev.ohmyoops.ppm.state.assistant.resolveSelection
import dev.ohmyoops.ppm.state.assistant.sortedWaitingRows
import dev.ohmyoops.ppm.state.assistant.waitingLayout
import dev.ohmyoops.ppm.state.assistant.waitingSummary
import dev.ohmyoops.ppm.state.assistant.waitingView
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * What the screen is showing: the filters, the open request and the reply being typed.
 * One per `waitingRequest`, so opening the screen again from elsewhere applies the new filters at
 * once (`waiting-window.tsx`).
 */
internal class WaitingPick(project: String?, kind: WaitingKind?, card: String?, linkId: String?) {
    var project by mutableStateOf(project)
        private set
    var kind by mutableStateOf(kind)
        private set
    var selected by mutableStateOf(card)

    /** A card opened by id that is not among the open ones: an answered or finished request. */
    var linkId by mutableStateOf(linkId)
        private set
    var linked by mutableStateOf<AssistantCard?>(null)
    var linkError by mutableStateOf<String?>(null)
    var showCard by mutableStateOf(card != null)
    var reply by mutableStateOf<String?>(null)

    /** The row order last seen with the selection in it: where to go when the open request leaves. */
    var walked: List<String> = emptyList()

    fun select(id: String) {
        forgetLink()
        selected = id
        showCard = true
        reply = null
    }

    /** A card the list does not show, such as the one a follow-up came from. */
    fun link(id: String) {
        forgetLink()
        linkId = id
        selected = id
        showCard = true
        reply = null
    }

    /** A new filter starts from the top of its own list. */
    fun narrow(project: String?, kind: WaitingKind?) {
        forgetLink()
        this.project = project
        this.kind = kind
        selected = null
        walked = emptyList()
        reply = null
        showCard = false
    }

    private fun forgetLink() {
        linkId = null
        linked = null
        linkError = null
    }
}

/** "Waiting on you": every open request in a list, one of them open beside it or over it. */
@Composable
fun WaitingScreen(model: AppModel, tab: WorkspaceTab) {
    val store = model.assistant.store
    if (store == null) {
        Notice(PREPARING_TEXT)
        return
    }
    val view by store.view.collectAsState()
    LaunchedEffect(view.open, view.cards) { store.syncDecisionOrder() }

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }

    val request = tab.metadata["waitingRequest"].string
    val pick = remember(request) {
        val card = tab.metadata["waitingCard"].string
        WaitingPick(
            tab.metadata["waitingProject"].string,
            WaitingKind.from(tab.metadata["waitingKind"].string),
            card,
            card?.takeIf { id -> view.open?.none { it.id == id } != false },
        )
    }

    val prefs = model.waitingPrefs
    val open = view.open.orEmpty()
    val waiting = open.filter(::isWaitingCard)
    val rows = sortedWaitingRows(waitingView(open, pick.project, pick.kind), prefs.sort, now)
    val rowIds = rows.map { it.id }
    // A jump asked while this screen is up (a follow-up, a withdrawn card's new one) opens that card here.
    val jumps = remember { view.jumpNonce }
    LaunchedEffect(view.jumpNonce) {
        if (view.jumpNonce == jumps) return@LaunchedEffect
        val id = view.jumpCardId ?: return@LaunchedEffect
        if (id in rowIds) pick.select(id) else pick.link(id)
    }
    val linkId = pick.linkId
    val shownId = if (linkId != null) pick.selected else resolveSelection(pick.selected, rowIds, pick.walked)
    val index = rowIds.indexOf(shownId)
    // A linked card that turns out to be open (the list arrived after the link) is read from the list.
    val current = rows.getOrNull(index) ?: open.firstOrNull { it.id == linkId } ?: pick.linked.takeIf { linkId == pick.selected }
    SideEffect {
        if (view.open == null) return@SideEffect
        // Pinned, so a list that reorders never changes what is open.
        if (linkId == null && pick.selected != shownId) pick.selected = shownId
        if (index >= 0) pick.walked = rowIds
        if (pick.reply != null && pick.reply != current?.id) pick.reply = null
    }

    LaunchedEffect(pick, linkId) {
        if (linkId == null) return@LaunchedEffect
        val api = model.api ?: return@LaunchedEffect
        val card = try {
            api.assistantCard(linkId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: Exception) {
            null
        }
        // On the main thread: an effect can resume on the worker that read, and the write is then never drawn.
        withContext(Dispatchers.Main) {
            pick.linked = card
            if (card == null) pick.linkError = "This card could not be loaded."
        }
    }

    val tokens = LocalPpmTokens.current
    BoxWithConstraints(Modifier.fillMaxSize().testTag("waiting-screen")) {
        val layout = waitingLayout(maxWidth.value)
        val narrow = layout == WaitingLayout.NARROW
        var railOpen by remember(layout) { mutableStateOf(false) }
        val empty = view.open != null && waiting.isEmpty()
        val showCard = pick.showCard && current != null
        val reading = current != null && (pick.showCard || !narrow)
        LaunchedEffect(current?.id, reading) { if (reading) prefs.markSeen(current.id) }
        val unread = rows.filter { isUnreadCard(it, prefs.seen) }.mapTo(HashSet()) { it.id }
        // Only a phone swaps the list away: wider, the web keeps it (and the side lists) even when empty.
        val listShown = !(narrow && (showCard || empty)) && (layout != WaitingLayout.MEDIUM || railOpen)
        val side: @Composable () -> Unit = {
            WaitingSideSections(model, store, view, current?.id.takeUnless { narrow }, now) {
                railOpen = false
                pick.link(it)
            }
        }
        val mainShown = !narrow || showCard || empty
        BackHandler(enabled = narrow && showCard) {
            pick.showCard = false
            pick.reply = null
        }
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                BasicText("Waiting on you", style = ppmText(15f, FontWeight.SemiBold).copy(color = tokens.text.color))
                BasicText(waitingSummary(open), style = ppmText(12f).copy(color = tokens.text3.color))
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
            Row(Modifier.fillMaxWidth().weight(1f)) {
                if (layout == WaitingLayout.MEDIUM) {
                    WaitingRail(rows, current?.id, unread, onOpenList = { railOpen = !railOpen }, onSelect = {
                        railOpen = false
                        pick.select(it)
                    })
                    Box(Modifier.width(1.dp).fillMaxHeight().background(tokens.border.color))
                }
                if (listShown) {
                    val width = when (layout) {
                        WaitingLayout.NARROW -> Modifier.weight(1f)
                        WaitingLayout.MEDIUM -> Modifier.width(300.dp)
                        WaitingLayout.WIDE -> Modifier.width(340.dp)
                    }
                    WaitingList(
                        pick = pick,
                        waiting = waiting,
                        rows = rows,
                        currentId = current?.id.takeUnless { narrow },
                        loaded = view.open != null,
                        now = now,
                        sort = prefs.sort,
                        onSort = prefs::chooseSort,
                        unread = unread,
                        onSelect = {
                            railOpen = false
                            pick.select(it)
                        },
                        modifier = width.fillMaxHeight(),
                        footer = side,
                        tools = {
                            if (pick.kind == WaitingKind.REPORTS) {
                                WaitingDismissReports(model, store, pick.project, disabled = rows.isEmpty())
                            }
                        },
                    )
                    if (!narrow) Box(Modifier.width(1.dp).fillMaxHeight().background(tokens.border.color))
                }
                if (mainShown) {
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        if (current != null) {
                            WaitingDetail(model, store, view, pick, current, index, rows, narrow, now)
                        } else {
                            WaitingEmpty(pick, loaded = view.open != null, empty = empty, footer = side.takeIf { empty && narrow })
                        }
                    }
                }
            }
        }
    }
}
