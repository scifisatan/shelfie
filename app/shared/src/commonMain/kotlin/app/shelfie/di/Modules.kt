package app.shelfie.di

import app.shelfie.data.FolderRepository
import app.shelfie.data.ItemRepository
import app.shelfie.data.ListRepository
import app.shelfie.data.LogbookRepository
import app.shelfie.data.TagRepository
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.data.MetadataService
import app.shelfie.data.remote.ApiConfig
import app.shelfie.data.CatalogRepository
import app.shelfie.data.remote.ShelfieApi
import app.shelfie.data.remote.createHttpClient
import app.shelfie.ui.home.HomeViewModel
import app.shelfie.ui.item.ItemDetailViewModel
import app.shelfie.ui.add.ProviderSearchViewModel
import app.shelfie.ui.list.ListViewModel
import app.shelfie.ui.logbook.LogbookViewModel
import app.shelfie.ui.search.SearchViewModel
import app.shelfie.ui.tags.TagItemsViewModel
import app.shelfie.ui.tags.TagsViewModel
import app.shelfie.util.WallClock
import org.koin.core.KoinApplication
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.KoinAppDeclaration
import org.koin.dsl.module

val dataModule = module {
    single { DatabaseProvider(get()) }
    single { WallClock.System }
    single { FolderRepository(get(), get()) }
    single { ListRepository(get(), get()) }
    single { ItemRepository(get(), get()) }
    single { TagRepository(get(), get()) }
    single { LogbookRepository(get()) }

    single { createHttpClient(sendUserAgent = get<HttpPlatform>().sendUserAgent) }
    single { ShelfieApi(get(), get()) }
    single { CatalogRepository(get(), get(), get()) }
    single { MetadataService(get(), get()) }
}

val viewModelModule = module {
    viewModel { params -> HomeViewModel(params.getOrNull(), get(), get()) }
    viewModel { params -> ListViewModel(params.get(), get(), get(), get()) }
    viewModel { params -> ItemDetailViewModel(params.get(), get(), get(), get(), get()) }
    viewModel { params -> ProviderSearchViewModel(params.get(), get(), get(), get(), get()) }
    viewModel { params -> TagItemsViewModel(params.get(), get()) }
    viewModelOf(::TagsViewModel)
    viewModelOf(::SearchViewModel)
    viewModelOf(::LogbookViewModel)
}

/** Platform differences for HTTP. [sendUserAgent]: false on the web, where the browser sets it. */
data class HttpPlatform(val sendUserAgent: Boolean = true)

/** `api.baseUrl` from gradle.properties when set, else [platformDefault] (local `wrangler dev`). */
fun apiConfig(platformDefault: String) =
    ApiConfig(app.shelfie.config.AppConfig.API_BASE_URL.ifBlank { platformDefault })

/** Must provide a [app.shelfie.data.db.DriverFactory], an [ApiConfig] and an [HttpPlatform]. */
expect val platformModule: Module

fun initKoin(appDeclaration: KoinAppDeclaration = {}): KoinApplication = startKoin {
    appDeclaration()
    modules(platformModule, dataModule, viewModelModule)
}
