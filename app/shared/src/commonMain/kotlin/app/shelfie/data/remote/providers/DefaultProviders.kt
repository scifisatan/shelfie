package app.shelfie.data.remote.providers

import app.shelfie.config.ProviderKeys
import app.shelfie.data.remote.ProviderHttp
import app.shelfie.data.remote.ProviderRegistry

/**
 * All adapters, in order of preference per category. TV lists TMDB before TVmaze, so TVmaze takes
 * over when no TMDB key is configured. Wines, beers, links and to-dos have no provider (manual add).
 */
fun defaultProviderRegistry(http: ProviderHttp) = ProviderRegistry(
    listOf(
        TmdbProvider(http, ProviderKeys.TMDB),
        TvMazeProvider(http),
        OpenLibraryProvider(http),
        AniListProvider(http),
        ITunesProvider(http),
        RawgProvider(http, ProviderKeys.RAWG),
        PhotonProvider(http),
        BoardGameGeekProvider(),
    ),
)
