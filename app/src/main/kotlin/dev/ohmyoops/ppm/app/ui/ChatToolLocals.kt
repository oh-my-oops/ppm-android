package dev.ohmyoops.ppm.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidedValue
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ChatTab
import dev.ohmyoops.ppm.app.ErrorToastMessage
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import dev.ohmyoops.ppm.chat.LocalAnswerListen
import dev.ohmyoops.ppm.chat.LocalCompactToolRows
import dev.ohmyoops.ppm.chat.LocalOpenToolOutput
import dev.ohmyoops.ppm.chat.LocalSelectionQuote
import dev.ohmyoops.ppm.chat.LocalShellBackground
import dev.ohmyoops.ppm.chat.SelectionQuoteActions
import dev.ohmyoops.ppm.state.ChatController
import dev.ohmyoops.ppm.state.ChatState
import dev.ohmyoops.ppm.state.MessageReply
import dev.ohmyoops.ppm.state.ToolRowRules
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What the transcript's tool rows and shell blocks need from the app (ppm/152): the device's
 * "Compact tool rows" switch, "Run in background" for a connected Claude chat, and "Open in editor".
 */
@Composable
internal fun chatToolLocals(model: AppModel, tab: ChatTab, chat: ChatController, state: ChatState): Array<ProvidedValue<*>> = arrayOf(
    LocalCompactToolRows provides model.chatPrefs.compactToolRows,
    LocalShellBackground provides if (tab.providerId == "claude" && state.connected) chat::backgroundTool else null,
    LocalOpenToolOutput provides { title: String, text: String -> openToolOutput(model, tab.project, title, text) },
    LocalSelectionQuote provides selectionQuote(model, tab, state),
    LocalAnswerListen provides answerListen(model, tab, state),
)

/** Listen under each answer (ppm/156): who reads is read again whenever Settings or the host's status changes. */
@Composable
private fun answerListen(model: AppModel, tab: ChatTab, state: ChatState): dev.ohmyoops.ppm.state.AnswerListen? {
    val voice = model.voiceReplies
    val api = model.api
    LaunchedEffect(voice, api, model.events) { voice.ensure() }
    val sessionId = tab.session?.id ?: state.sessionId
    val mode = voice.mode()
    return remember(voice, sessionId, tab.project, mode) { voice.listenFor(sessionId, tab.project) }
}

/**
 * Quote and Ask on the side over text selected in a message (ppm/152): Quote is a Reply carrying only
 * the excerpt; Ask on the side puts a `/btw` about it in an empty box. Neither while the draft or an
 * edit's version is on its way.
 */
private fun selectionQuote(model: AppModel, tab: ChatTab, state: ChatState): SelectionQuoteActions? {
    if (tab.draftLoading || tab.editForking) return null
    val sessionId = tab.session?.id ?: state.sessionId ?: return null
    val providerId = tab.providerId
    return SelectionQuoteActions(
        onQuote = { text ->
            val item = MessageReply.itemForExcerpt(state.items, text)
            val base = item?.let { MessageReply.create(it, sessionId, providerId) }
            if (base != null) tab.selectReply(MessageReply.excerpt(base, text))
        },
        onAskSide = if (providerId == "claude") { text ->
            if (tab.draft.text.isNotBlank()) {
                model.toast(ErrorToastMessage("Send or clear your message first, then ask on the side", kind = ErrorToastMessage.Kind.INFO))
            } else {
                tab.draft.setTextAndPlaceCursorAtEnd(MessageReply.sideQuestionDraft(text))
                tab.edited()
                tab.requestFocus()
            }
        } else {
            null
        },
    )
}

/** A tool's whole output in a read-only editor tab, JSON highlighted as JSON, cut at a megabyte (`openOutputInTab`). */
internal fun openToolOutput(model: AppModel, project: String?, title: String, text: String) {
    model.openWorkspaceTab(
        type = "editor",
        title = title,
        projectId = null,
        metadata = buildJsonObject {
            put("inlineContent", ToolRowRules.openInTabContent(text))
            put("inlineLanguage", ToolRowRules.openInTabLanguage(text))
            if (project != null) put("projectName", project)
        },
    )
}
