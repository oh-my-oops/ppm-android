package dev.ohmyoops.ppm.app.ui.org

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.vector

/*
 * The icons an agent may carry (`org-icons.ts`): each kebab-case name of `ORG_ICONS` drawn with the
 * app's product icon of that name. Two of them the generated set does not ship, so they are built
 * here from the web's own path data (Fluent's 20×20 glyphs, filled).
 */

private fun glyph(name: String, d: String): ImageVector =
    ImageVector.Builder(name = name, defaultWidth = 20.dp, defaultHeight = 20.dp, viewportWidth = 20f, viewportHeight = 20f)
        .addPath(addPathNodes(d), fill = SolidColor(Color.Black))
        .build()

private val gitPullRequest: ImageVector by lazy {
    glyph(
        "GitPullRequest",
        "M5.5 7.959a3 3 0 1 0-1 0v4.082a3 3 0 1 0 1 0zM5 7a2 2 0 1 1 0-4a2 2 0 0 1 0 4m2 8a2 2 0 1 1-4 0a2 2 0 0 1 4 0" +
            "m4.146-8.146a.5.5 0 0 0 .708-.708L10.707 5H12.5A2.5 2.5 0 0 1 15 7.5V12a3 3 0 1 0 1 .17V7.5A3.5 3.5 0 0 0 12.5 4h-1.793" +
            "l1.147-1.146a.5.5 0 0 0-.708-.708l-2 2a.5.5 0 0 0 0 .708zM17 15a2 2 0 1 1-4 0a2 2 0 0 1 4 0",
    )
}

private val ticket: ImageVector by lazy {
    glyph(
        "Ticket",
        "M9.943 2.59a2 2 0 0 1 2.829 0l.907.908c.3.301.265.739.063 1.013a1.25 1.25 0 0 0 1.745 1.746l.11-.068a.78.78 0 0 1 .846.079" +
            "l.058.052l.917.917c.78.781.781 2.048 0 2.83l-7.353 7.353a2 2 0 0 1-2.829 0l-.917-.917c-.3-.301-.265-.74-.063-1.014l.103-.164" +
            "a1.25 1.25 0 0 0-1.85-1.582c-.273.202-.712.237-1.013-.063l-.906-.906a2 2 0 0 1 0-2.83zm2.122.708a1 1 0 0 0-1.415 0L8.832 5.115" +
            "l1.07 1.07a.5.5 0 0 1-.707.708l-1.07-1.07l-4.828 4.828a1 1 0 0 0 0 1.415l.77.77a2.25 2.25 0 0 1 3.096 3.096l.78.781" +
            "a1 1 0 0 0 1.414 0l4.83-4.83l-1.078-1.076a.5.5 0 0 1 .707-.707l1.078 1.077l1.817-1.818c.39-.39.39-1.024 0-1.415l-.781-.78" +
            "a2.23 2.23 0 0 1-1.18.336a2.25 2.25 0 0 1-1.915-3.432zM10.609 7.6a.5.5 0 0 1 .707 0l1.086 1.086a.5.5 0 0 1-.707.707" +
            "L10.61 8.307a.5.5 0 0 1 0-.707",
    )
}

/** The glyph an agent's icon name stands for; an unknown name draws the default robot. */
fun orgIconVector(name: String?): ImageVector = when (name) {
    "users" -> ProductIcon.Users.vector
    "user-round" -> ProductIcon.UserRound.vector
    "brain" -> ProductIcon.Brain.vector
    "sparkles" -> ProductIcon.Sparkles.vector
    "zap" -> ProductIcon.Zap.vector
    "git-pull-request" -> gitPullRequest
    "git-branch" -> ProductIcon.GitBranch.vector
    "git-merge" -> ProductIcon.GitMerge.vector
    "arrow-up-circle" -> ProductIcon.ArrowUpCircle.vector
    "cloud-upload" -> ProductIcon.CloudUpload.vector
    "bug" -> ProductIcon.Bug.vector
    "flask-conical" -> ProductIcon.FlaskConical.vector
    "code" -> ProductIcon.Code.vector
    "terminal" -> ProductIcon.Terminal.vector
    "database" -> ProductIcon.Database.vector
    "wrench" -> ProductIcon.Wrench.vector
    "send" -> ProductIcon.Send.vector
    "message-circle" -> ProductIcon.MessageCircle.vector
    "hash" -> ProductIcon.Hash.vector
    "bell" -> ProductIcon.Bell.vector
    "calendar-clock" -> ProductIcon.CalendarClock.vector
    "list-todo" -> ProductIcon.ListTodo.vector
    "clipboard-list" -> ProductIcon.ClipboardList.vector
    "file-text" -> ProductIcon.FileText.vector
    "search" -> ProductIcon.Search.vector
    "shield-check" -> ProductIcon.ShieldCheck.vector
    "globe" -> ProductIcon.Globe.vector
    "palette" -> ProductIcon.Palette.vector
    "monitor-smartphone" -> ProductIcon.MonitorSmartphone.vector
    "ticket" -> ticket
    "lightbulb" -> ProductIcon.Lightbulb.vector
    "gauge" -> ProductIcon.Gauge.vector
    else -> ProductIcon.Bot.vector
}
