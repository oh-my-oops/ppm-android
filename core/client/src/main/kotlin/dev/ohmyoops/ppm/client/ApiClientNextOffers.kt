package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.NEXT_MESSAGE_SUGGESTIONS_PATH
import dev.ohmyoops.ppm.protocol.NEXT_STEP_SETTINGS_PATH
import dev.ohmyoops.ppm.protocol.NextStepSettings
import dev.ohmyoops.ppm.protocol.SuggestionSettings
import kotlinx.serialization.json.JsonObject

/** Next-message suggestions' settings (ppm-rs). A 404 from an older server comes back as [PpmError]. */
suspend fun ApiClient.suggestionSettings(): SuggestionSettings =
    SuggestionSettings.from(call("GET", NEXT_MESSAGE_SUGGESTIONS_PATH)) ?: throw PpmError.BadResponse("The server sent no suggestion settings")

/** Saves any subset of the settings (`enabled`, `provider`, `model`, `claude_native`, `daily_budget_usd`, `telegram`). */
suspend fun ApiClient.saveSuggestionSettings(patch: JsonObject): SuggestionSettings =
    SuggestionSettings.from(call("PUT", NEXT_MESSAGE_SUGGESTIONS_PATH, body = patch)) ?: throw PpmError.BadResponse("The server sent no suggestion settings")

/** The next-step box's settings (ppm/155). */
suspend fun ApiClient.nextStepSettings(): NextStepSettings =
    NextStepSettings.from(call("GET", NEXT_STEP_SETTINGS_PATH)) ?: throw PpmError.BadResponse("The server sent no next-step settings")

/** Saves any subset of `tool`, `fallback`, `daily_budget_usd`. */
suspend fun ApiClient.saveNextStepSettings(patch: JsonObject): NextStepSettings =
    NextStepSettings.from(call("PUT", NEXT_STEP_SETTINGS_PATH, body = patch)) ?: throw PpmError.BadResponse("The server sent no next-step settings")
