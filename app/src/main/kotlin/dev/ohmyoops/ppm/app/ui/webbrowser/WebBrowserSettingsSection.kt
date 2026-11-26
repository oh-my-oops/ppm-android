package dev.ohmyoops.ppm.app.ui.webbrowser

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.ConfirmDialog
import dev.ohmyoops.ppm.app.ui.SelectField
import dev.ohmyoops.ppm.app.ui.SelectOption
import dev.ohmyoops.ppm.app.ui.SettingsSectionTitle
import dev.ohmyoops.ppm.app.ui.SettingsTextInput
import dev.ohmyoops.ppm.app.ui.SettingsToggleRow
import dev.ohmyoops.ppm.client.clearWebBrowserData
import dev.ohmyoops.ppm.client.saveWebBrowserSettings
import dev.ohmyoops.ppm.client.webBrowserCapabilities
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.webbrowser.WEB_BROWSER_AUTO_FPS_CAP
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserCapabilities
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Settings → Web Browser (`web-browser-settings-section.tsx`): on/off, which installed browser
 * runs, the memory limits, picture quality, sound, AI control and the reach switches, each warned
 * about. Every change is saved at once, and the rail/drawer entry is asked again after it.
 */
@Composable
internal fun WebBrowserSettingsSection(model: AppModel) {
    val api = model.api
    val scope = rememberCoroutineScope()
    var caps by remember { mutableStateOf<WebBrowserCapabilities?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    LaunchedEffect(api) {
        if (api == null) return@LaunchedEffect
        try {
            caps = api.webBrowserCapabilities()
            loadError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // An older PPM has no such route: say so here rather than fail the whole Settings page.
            loadError = e.message ?: "Could not load the web browser's settings"
        }
    }
    WebBrowserSettingsContent(
        caps = caps,
        loadError = loadError,
        save = { next ->
            val client = api ?: return@WebBrowserSettingsContent
            val shown = caps ?: return@WebBrowserSettingsContent
            scope.launch {
                try {
                    val saved = client.saveWebBrowserSettings(next)
                    caps = (caps ?: shown).copy(settings = saved, enabled = saved.enabled)
                    model.refreshWebBrowserAvailable()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    model.toast(ErrorToastMessage("Could not save", e.message))
                }
            }
        },
        openBrowser = { model.openWebBrowser() },
        clearData = { confirmClear = true },
    )
    if (confirmClear) {
        ConfirmDialog(
            title = "Clear browsing data",
            message = "Clear the browser's logins, history and downloads on the host?",
            confirm = "Clear",
            confirmTestTag = "web-browser-settings-clear-confirm",
            onConfirm = {
                confirmClear = false
                val client = api ?: return@ConfirmDialog
                scope.launch {
                    try {
                        client.clearWebBrowserData()
                        model.toast(ErrorToastMessage("Browsing data cleared", kind = ErrorToastMessage.Kind.SUCCESS))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        model.toast(ErrorToastMessage("Could not clear browsing data", e.message))
                    }
                }
            },
            onDismiss = { confirmClear = false },
        )
    }
}

/** The section with nothing behind it: what [caps] says, and [save] with the whole settings changed. */
@Composable
internal fun WebBrowserSettingsContent(
    caps: WebBrowserCapabilities?,
    loadError: String?,
    save: (WebBrowserSettings) -> Unit,
    openBrowser: () -> Unit,
    clearData: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val muted = ppmText(12f, lineHeight = 19.5f).copy(color = tokens.text3.color)
    if (caps == null) {
        BasicText(
            loadError ?: "Loading…",
            Modifier.testTag("web-browser-settings-loading"),
            style = ppmText(13f).copy(color = (if (loadError != null) tokens.error else tokens.text3).color),
        )
        return
    }
    val s = caps.settings
    // The reach switches cannot be widened from a public link.
    val locked = caps.publicRequest
    Column(Modifier.fillMaxWidth().testTag("web-browser-settings"), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsSectionTitle("Web browser")
            BasicText(
                "A Chrome that runs on this host, shown in a PPM window (a tab on a phone). It uses its own profile: no logins shared with your Chrome or with AI chats' Playwright.",
                style = muted,
            )
            SettingsToggleRow("Turn on the web browser", "", s.enabled == true, { save(s.copy(enabled = it)) }, testTag = "web-browser-settings-enabled")
            if (s.enabled == true) WbTextButton("Open the browser", tone = WbTone.OUTLINE, icon = ProductIcon.Globe, onClick = openBrowser)
            if (caps.browsers.isEmpty()) {
                Warning("No Chrome or Edge found on this host.${caps.installHint?.let { " $it" }.orEmpty()}")
            } else {
                LabeledRow("Browser on this host") {
                    SelectField(
                        value = s.browserPath ?: caps.browsers.first().path,
                        options = caps.browsers.map { SelectOption(it.path, "${it.name} ${it.version}".trim()) },
                        onValueChange = { save(s.copy(browserPath = it)) },
                        modifier = Modifier.widthIn(max = 240.dp),
                        enabled = !locked,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsSectionTitle("Memory")
            LabeledRow(
                buildAnnotatedString {
                    append("Most tabs at once ")
                    withStyle(SpanStyle(color = tokens.text3.color)) { append("(each page costs 100–500 MB)") }
                },
            ) {
                NumberBox(s.maxTabs, WebBrowserSettings.MAX_TABS, "web-browser-settings-max-tabs") { save(s.copy(maxTabs = it)) }
            }
            LabeledRow(buildAnnotatedString { append("Stop the browser after this many minutes unused") }) {
                NumberBox(s.idleStopMinutes, WebBrowserSettings.IDLE_STOP_MINUTES, "web-browser-settings-idle") { save(s.copy(idleStopMinutes = it)) }
            }
            val preset = s.qualityPreset
            LabeledRow(
                buildAnnotatedString {
                    append("Picture ")
                    withStyle(SpanStyle(color = tokens.text3.color)) { append("(more frames cost more bandwidth)") }
                },
            ) {
                SelectField(
                    value = preset,
                    options = buildList {
                        add(SelectOption("auto", "Auto (up to $WEB_BROWSER_AUTO_FPS_CAP fps, follows the connection)"))
                        add(SelectOption("saver", "Saver (8 fps)"))
                        add(SelectOption("balanced", "Balanced (12 fps)"))
                        add(SelectOption("smooth", "Smooth (20 fps)"))
                        if (preset == "custom") add(SelectOption("custom", "Custom (${s.fpsCap} fps)"))
                    },
                    onValueChange = { id -> if (id != "custom") save(s.withQualityPreset(id)) },
                    modifier = Modifier.widthIn(max = 240.dp),
                )
            }
            SettingsToggleRow(
                "Sound",
                "Pages' sound plays on the device you view from; the host's speakers stay silent.",
                s.audio,
                { save(s.copy(audio = it)) },
                testTag = "web-browser-settings-audio",
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsSectionTitle("What it may reach")
            if (locked) Warning("You are on a public link: these can only be changed from the LAN or Tailscale.")
            LockableToggle(locked, "Services on this machine (localhost)", "Dev servers and local tools. PPM's own ports are always blocked.", s.allowLocalhost, "web-browser-settings-localhost") {
                save(s.copy(allowLocalhost = it))
            }
            LockableToggle(locked, "Devices on your network (LAN)", "Router, NAS, printers. Cloud metadata addresses are always blocked.", s.allowLan, "web-browser-settings-lan") {
                save(s.copy(allowLan = it))
            }
            LockableToggle(locked, "Use it over a public link", "When off, the browser opens only from the LAN or Tailscale.", s.allowPublicTunnel, "web-browser-settings-public") {
                save(s.copy(allowPublicTunnel = it))
            }
            LockableToggle(
                locked,
                "Let AI chats drive it",
                "Each chat asks you once before it first uses the browser; you can take it back at any time.",
                s.aiControl,
                "web-browser-settings-ai",
            ) { save(s.copy(aiControl = it)) }
            if (s.allowPublicTunnel && (s.allowLocalhost || s.allowLan)) {
                val what = when {
                    s.allowLocalhost && s.allowLan -> " this machine's local services and the devices on your home network"
                    s.allowLocalhost -> " this machine's local services"
                    else -> " the devices on your home network"
                }
                Warning("With a public link on, anyone holding PPM's password over the Internet can use this browser to open$what.")
            }
            if (s.aiControl) Warning("A page can try to talk an AI into clicking things on sites this browser is signed in to.")
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsSectionTitle("Data")
            WbTextButton("Clear browsing data…", tone = WbTone.OUTLINE, onClick = clearData)
        }
    }
}

@Composable
private fun LabeledRow(label: String, control: @Composable () -> Unit) =
    LabeledRow(buildAnnotatedString { append(label) }, control)

@Composable
private fun LabeledRow(label: androidx.compose.ui.text.AnnotatedString, control: @Composable () -> Unit) {
    val tokens = LocalPpmTokens.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BasicText(label, Modifier.weight(1f), style = ppmText(13f).copy(color = tokens.text.color))
        control()
    }
}

/** A number saved as soon as it is a whole number inside [range]; anything else waits for more typing. */
@Composable
private fun NumberBox(value: Int, range: IntRange, tag: String, save: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    SettingsTextInput(
        value = text,
        onValueChange = { next ->
            text = next.filter { it.isDigit() }.take(3)
            text.toIntOrNull()?.takeIf { it in range && it != value }?.let(save)
        },
        placeholder = "",
        modifier = Modifier.width(80.dp).testTag(tag),
        keyboardType = KeyboardType.Number,
    )
}

/** A switch that cannot be changed over a public link (`disabled={locked}`). */
@Composable
private fun LockableToggle(locked: Boolean, title: String, body: String, checked: Boolean, tag: String, change: (Boolean) -> Unit) {
    Box(Modifier.alpha(if (locked) 0.5f else 1f)) {
        SettingsToggleRow(title, body, checked, { if (!locked) change(it) }, testTag = tag)
    }
}

/** `warn`: an amber note with a warning sign. */
@Composable
private fun Warning(text: String) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(tokens.warning.opacity(0.1).color).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(ProductIcon.AlertTriangle, 16.dp, tokens.warning.color)
        BasicText(text, style = ppmText(12f, lineHeight = 19.5f).copy(color = tokens.text.color))
    }
}
