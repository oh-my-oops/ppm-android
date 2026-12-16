package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.nextStepSettings
import dev.ohmyoops.ppm.client.saveNextStepSettings
import dev.ohmyoops.ppm.client.saveSuggestionSettings
import dev.ohmyoops.ppm.client.suggestionSettings
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.NextStepSettings
import dev.ohmyoops.ppm.protocol.SuggestionSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.util.Locale

/**
 * Settings → AI Provider: next-message suggestions and the next-step box (ppm-rs,
 * `next-message-suggestions-settings.tsx`, `next-step-settings.tsx`). Each reads its own route; switches
 * save at once, text and numbers as the field loses the focus. A server without the route (an older PPM)
 * shows nothing for that block.
 */
@Composable
internal fun NextOffersSettings(model: AppModel, liveRevision: Any?) {
    val api = model.api ?: return
    Column(verticalArrangement = Arrangement.spacedBy(if (LocalPpmMobile.current) 12.dp else 8.dp)) {
        SuggestionSettingsBlock(api, liveRevision)
        NextStepSettingsBlock(api, liveRevision)
    }
}

/** A daily cap typed in a field: the number brought into range, or null for nothing valid (`onBlur` of the caps). */
internal fun typedCap(text: String, min: Double, max: Double): Double? {
    val raw = text.trim().toDoubleOrNull() ?: return null
    if (!raw.isFinite()) return null
    return raw.coerceIn(min, max)
}

internal fun formatUsd(v: Double): String = String.format(Locale.US, "%.2f", v)

/** `0.5` as the web's number input shows it, no trailing zeros. */
internal fun capText(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else v.toString()

@Composable
private fun SuggestionSettingsBlock(api: ApiClient, liveRevision: Any?) {
    var data by remember { mutableStateOf<SuggestionSettings?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var missing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(api, liveRevision) {
        try {
            data = api.suggestionSettings()
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (data == null) missing = true
            error = e.message
        }
    }
    fun save(patch: JsonObject) {
        saving = true
        error = null
        scope.launch {
            try {
                data = api.saveSuggestionSettings(patch)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            } finally {
                saving = false
            }
        }
    }
    val s = data
    if (s == null) {
        if (!missing) OffersCard { BasicText("Loading suggestions…", style = noteStyle()) }
        return
    }
    OffersCard(Modifier.testTag("settings-next-message-suggestions")) {
        OffersSwitch(
            "Suggest my next message", s.enabled, !saving, "suggestions-enabled",
            "After a turn you typed, offer the message you are likely to send next: ghost text in the box on a tablet (Tab to use it), a chip above the box on a phone. Nothing is sent until you send it.",
        ) { save(patch("enabled", it)) }
        OffersText("Suggestion model provider", s.provider, s.provider, !saving, "suggestions-provider") { v ->
            if (v.isNotBlank() && v.trim() != s.provider) save(patch("provider", v.trim()))
        }
        OffersText("Suggestion model", s.model, SuggestionSettings.DEFAULT_MODEL, !saving, "suggestions-model") { v ->
            if (v.isNotBlank() && v.trim() != s.model) save(patch("model", v.trim()))
        }
        OffersCap(
            "Daily cap (USD)", s.dailyBudgetUsd, SuggestionSettings.BUDGET_MIN, SuggestionSettings.BUDGET_MAX, !saving, "suggestions-cap",
            "Spent today: $${formatUsd(s.spentTodayUsd)}. At the cap, no more suggestions until tomorrow; 0 means none.",
        ) { save(patch("daily_budget_usd", it)) }
        OffersSwitch(
            "Telegram button", s.telegram, !saving, "suggestions-telegram",
            "Offer the suggestion as a button under the PPM Assistant's answer on Telegram.",
        ) { save(patch("telegram", it)) }
        OffersSwitch(
            "Use Claude's own suggestions in Claude chats", s.claudeNative, !saving, "suggestions-claude-native",
            "Higher quality, but paid on every turn, automated turns included, and not limited by the daily cap. Applies to Claude chats started after the change; a chat already running keeps its setting until its process restarts.",
        ) { save(patch("claude_native", it)) }
        error?.let { BasicText(it, style = noteStyle().copy(color = LocalPpmTokens.current.error.color)) }
    }
}

@Composable
private fun NextStepSettingsBlock(api: ApiClient, liveRevision: Any?) {
    var data by remember { mutableStateOf<NextStepSettings?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var missing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(api, liveRevision) {
        try {
            data = api.nextStepSettings()
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (data == null) missing = true
            error = e.message
        }
    }
    fun save(patch: JsonObject) {
        saving = true
        error = null
        scope.launch {
            try {
                data = api.saveNextStepSettings(patch)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            } finally {
                saving = false
            }
        }
    }
    val s = data
    if (s == null) {
        if (!missing) OffersCard { BasicText("Loading next-step box…", style = noteStyle()) }
        return
    }
    OffersCard(Modifier.testTag("settings-next-step")) {
        OffersSwitch(
            "Next-step box", s.tool, !saving, "next-step-tool",
            "At the end of a turn that leaves you a decision, the AI puts its question and up to three reply buttons under the answer, in PPM and on Telegram. A button sends its label as your message; Ctrl/⌘+Enter presses the first while the message box is empty.",
        ) { save(patch("tool", it)) }
        OffersSwitch(
            "Fill it when the AI did not", s.fallback, !saving, "next-step-fallback",
            "When an answer to your message ends on a question but the AI left the box empty, a cheap model reads that answer and fills the box. It runs on the suggestion model above, within the cap below.",
        ) { save(patch("fallback", it)) }
        OffersCap(
            "Fallback daily cap (USD)", s.dailyBudgetUsd, NextStepSettings.BUDGET_MIN, NextStepSettings.BUDGET_MAX, !saving, "next-step-cap",
            "Spent today: $${formatUsd(s.spentTodayUsd)}. At the cap, the fallback stops until tomorrow; 0 means never.",
        ) { save(patch("daily_budget_usd", it)) }
        error?.let { BasicText(it, style = noteStyle().copy(color = LocalPpmTokens.current.error.color)) }
    }
}

private fun patch(key: String, value: Boolean) = buildJsonObject { put(key, JsonPrimitive(value)) }
private fun patch(key: String, value: String) = buildJsonObject { put(key, JsonPrimitive(value)) }
private fun patch(key: String, value: Double) = buildJsonObject { put(key, JsonPrimitive(value)) }

@Composable
private fun noteStyle() = ppmText(if (LocalPpmMobile.current) 12f else 11f, lineHeight = 16f).copy(color = LocalPpmTokens.current.text3.color)

/** `rounded-md border p-3 space-y-3`; a phone's section card. */
@Composable
private fun OffersCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val shape = RoundedCornerShape(if (mobile) 14.dp else 6.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (mobile) tokens.panel.color else androidx.compose.ui.graphics.Color.Transparent)
            .cssBorder(if (mobile) tokens.borderSoft.color else tokens.border.color, shape)
            .padding(if (mobile) 14.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
private fun OffersSwitch(label: String, checked: Boolean, enabled: Boolean, tag: String, help: String, onChange: (Boolean) -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    Row(Modifier.fillMaxWidth().testTag("offers-$tag"), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText(label, style = ppmText(if (mobile) 14f else 12f, FontWeight.Medium, lineHeight = if (mobile) 20f else 16f).copy(color = tokens.text.color))
            BasicText(help, style = noteStyle())
        }
        PpmSwitch(checked, onChange, enabled = enabled)
    }
}

@Composable
private fun OffersText(label: String, saved: String, placeholder: String, enabled: Boolean, tag: String, onCommit: (String) -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    var text by remember(saved) { mutableStateOf(saved) }
    var focused by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText(label, style = ppmText(if (mobile) 14f else 12f, FontWeight.Medium, lineHeight = if (mobile) 20f else 16f).copy(color = tokens.text.color))
        SettingsTextInput(
            value = text,
            onValueChange = { if (enabled) text = it },
            placeholder = placeholder,
            modifier = Modifier.fillMaxWidth().testTag("offers-$tag").onFocusChanged { f ->
                if (focused && !f.isFocused) {
                    // A cleared field shows the saved value again rather than looking saved.
                    if (text.isBlank()) text = saved else onCommit(text)
                }
                focused = f.isFocused
            },
        )
    }
}

@Composable
private fun OffersCap(label: String, saved: Double, min: Double, max: Double, enabled: Boolean, tag: String, help: String, onCommit: (Double) -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    var text by remember(saved) { mutableStateOf(capText(saved)) }
    var focused by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText(label, style = ppmText(if (mobile) 14f else 12f, FontWeight.Medium, lineHeight = if (mobile) 20f else 16f).copy(color = tokens.text.color))
        SettingsTextInput(
            value = text,
            onValueChange = { typed -> if (enabled) text = typed.filter { it.isDigit() || it == '.' }.take(7) },
            placeholder = capText(saved),
            keyboardType = KeyboardType.Decimal,
            modifier = Modifier.fillMaxWidth().testTag("offers-$tag").onFocusChanged { f ->
                if (focused && !f.isFocused) {
                    val cap = typedCap(text, min, max)
                    text = capText(cap ?: saved)
                    if (cap != null && cap != saved) onCommit(cap)
                }
                focused = f.isFocused
            },
        )
        BasicText(help, style = noteStyle())
    }
}
