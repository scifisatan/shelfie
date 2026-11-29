package app.shelfie.di

import app.shelfie.data.ListsRepository
import app.shelfie.data.db.DatabaseProvider
import app.shelfie.data.remote.ShelfieApi
import app.shelfie.data.remote.createHttpClient
import app.shelfie.ui.lists.ListsViewModel
import org.koin.core.KoinApplication
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.KoinAppDeclaration
import org.koin.dsl.module

val commonModule = module {
    single { DatabaseProvider(get()) }
    single { createHttpClient() }
    single { ShelfieApi(get(), get()) }
    single { ListsRepository(get()) }
    viewModelOf(::ListsViewModel)
}

/** Must provide a [app.shelfie.data.db.DriverFactory] and an [app.shelfie.data.remote.ApiConfig]. */
expect val platformModule: Module

fun initKoin(appDeclaration: KoinAppDeclaration = {}): KoinApplication = startKoin {
    appDeclaration()
    modules(platformModule, commonModule)
}
