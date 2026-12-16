package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.OvernightLevelSet

/* Overnight mode's words (ppm/162, `overnight-client.ts`, `overnight-settings-section.tsx`). */

/** `AUTONOMY_LABEL`. */
fun overnightAutonomyLabel(level: String): String = when (level) {
    "manager_decides" -> "Manager decides"
    "no_limits" -> "No limits"
    else -> "Off"
}

/** Who set the level, as Settings says it (`levelSetBy`): only a press on a card is "you". */
fun overnightLevelSetBy(set: OvernightLevelSet): String = when (set.by) {
    "user" -> if (set.via == "telegram") "you (on Telegram)" else "you (on a card)"
    "ai" -> "an AI chat"
    else -> "a request to Settings or the API"
}

/** `CATEGORY_HINT`: what each dangerous category covers. */
fun overnightCategoryHint(key: String): String = when (key) {
    "push" -> "git push, gh pr merge, and anything that sends commits to a remote"
    "merge_shared" -> "Commits, merges, resets or rebases on any branch the night did not make (main, develop…)"
    "deploy" -> "Deploy scripts, kubectl, helm, terraform apply, docker push, npm/cargo publish"
    "migration" -> "Migration commands (prisma migrate, diesel, alembic, rails db:migrate, sqlx migrate…)"
    "prod_data" -> "Database clients pointed at anything but localhost, and production URLs"
    "data_delete" -> "rm and similar outside the night's worktree, dropping tables"
    "secrets" -> ".env files, keys and credential stores, printenv"
    "outbound" -> "Slack, email, Telegram, new issues or PRs, comments — anything another person reads"
    "remote_shell" -> "ssh, scp, rsync to other machines"
    "spend" -> "Paid APIs and purchases"
    "custom" -> "The commands and paths you add below"
    else -> ""
}

/** `STATE_LABEL`: a night's state. */
fun overnightNightState(state: String): String = when (state) {
    "planning" -> "Planning"
    "proposed" -> "Planned"
    "awaiting" -> "Waiting for your answer"
    "armed" -> "Starts tonight"
    "running" -> "Running"
    "done" -> "Done"
    "skipped" -> "Skipped"
    "stopped" -> "Stopped"
    else -> state
}

/** Whether a night in [state] can still be stopped. */
fun overnightNightStoppable(state: String): Boolean = state in setOf("planning", "proposed", "awaiting", "armed", "running")

/** A time field's value is a valid `HH:MM` (`TIME_RE`). */
fun isOvernightTime(v: String): Boolean = Regex("^([01]\\d|2[0-3]):[0-5]\\d$").matches(v)

/** A textarea's lines, trimmed, blanks dropped (`lines`). */
fun overnightLines(v: String): List<String> = v.split("\n").map { it.trim() }.filter { it.isNotEmpty() }

/** An Overnight report's pill (`outcomeLook`): label and tone, `need`, `info`, `fail` or `ok`. */
fun overnightOutcomeLook(outcome: String?): Pair<String, String> = when (outcome) {
    "waiting" -> "Waiting for you" to "need"
    "partly" -> "Partly done" to "info"
    "not_done" -> "Not done" to "fail"
    else -> "Done" to "ok"
}
