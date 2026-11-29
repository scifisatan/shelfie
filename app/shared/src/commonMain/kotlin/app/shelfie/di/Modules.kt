package app.shelfie.di

import app.shelfie.data.FolderRepository
import app.shelfie.data.ItemRepository
import app.shelfie.data.ListRepository
import app.shelfie.data.LogbookRepository
import app.shelfie.data.TagRepository
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.data.remote.ProviderRegistry
import app.shelfie.data.remote.TokenBrokerClient
import app.shelfie.data.remote.createHttpClient
import app.shelfie.ui.home.HomeViewModel
import app.shelfie.ui.item.ItemDetailViewModel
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

    single { createHttpClient() }
    single { TokenBrokerClient(get(), get()) }
    single { ProviderRegistry() }
}

val viewModelModule = module {
    viewModel { params -> HomeViewModel(params.getOrNull(), get(), get()) }
    viewModel { params -> ListViewModel(params.get(), get(), get(), get()) }
    viewModel { params -> ItemDetailViewModel(params.get(), get(), get(), get()) }
    viewModel { params -> TagItemsViewModel(params.get(), get()) }
    viewModelOf(::TagsViewModel)
    viewModelOf(::SearchViewModel)
    viewModelOf(::LogbookViewModel)
}

/** Must provide a [app.shelfie.data.db.DriverFactory] and an [app.shelfie.data.remote.ApiConfig]. */
expect val platformModule: Module

fun initKoin(appDeclaration: KoinAppDeclaration = {}): KoinApplication = startKoin {
    appDeclaration()
    modules(platformModule, dataModule, viewModelModule)
}
