package app.shelfie.data.remote.providers

import app.shelfie.data.remote.MetadataProvider
import app.shelfie.data.remote.ProviderAuth
import app.shelfie.data.remote.ProviderResult
import app.shelfie.data.remote.ProviderUnavailableException
import app.shelfie.model.Category

/**
 * BoardGameGeek's XML API2 now requires a registered application and a Bearer token: unauthenticated
 * requests to /xmlapi2/search and /xmlapi2/thing get `401 Unauthorized` (checked November 2026).
 * The token must stay secret, so this is a [ProviderAuth.BROKERED_TOKEN] provider. Until the Worker
 * brokers tokens it is unavailable and board games are added manually.
 */
class BoardGameGeekProvider : MetadataProvider {
    override val id = ID
    override val displayName = "BoardGameGeek"
    override val categories = setOf(Category.BOARD_GAMES)
    override val auth = ProviderAuth.BROKERED_TOKEN
    override val available = false
    override val unavailableReason = "BoardGameGeek search needs a registered API token, coming later"
    override val supportsDetails = false

    override suspend fun search(query: String, category: Category): List<ProviderResult> =
        throw ProviderUnavailableException(unavailableReason)

    override suspend fun details(externalId: String, category: Category): ProviderResult? = null

    companion object {
        const val ID = "bgg"
    }
}
