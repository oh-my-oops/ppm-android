package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.LoadedRulesChange

/**
 * A `rules_change` card and its held change read whole from the layer (`fetchRulesChangeReview`):
 * what the card and the `/rules-change/<id>` link show before Approve. Only reads; Approve and Revert
 * still go through the decision routes, which refuse a hash no longer waiting. A server older than
 * the review answers 404, which the card shows as "could not be loaded" with the way to decide elsewhere.
 */
suspend fun ApiClient.rulesChangeReview(cardId: String): LoadedRulesChange =
    LoadedRulesChange.from(call("GET", "/api/assistant/cards/${ApiClient.escape(cardId)}/rules-change"))
        ?: throw PpmError.BadResponse("The server did not answer with the rules change.")
