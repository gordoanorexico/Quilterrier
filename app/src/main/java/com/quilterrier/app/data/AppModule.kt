package com.quilterrier.app.data

import com.quilterrier.app.data.datasource.CategoryDataSource
import com.quilterrier.app.data.datasource.DirectoryDataSource
import com.quilterrier.app.data.datasource.EventDataSource
import com.quilterrier.app.data.datasource.LocalCategoryDataSource
import com.quilterrier.app.data.datasource.LocalDirectoryDataSource
import com.quilterrier.app.data.datasource.LocalEventDataSource
import com.quilterrier.app.data.datasource.LocalPetDataSource
import com.quilterrier.app.data.datasource.LocalProductDataSource
import com.quilterrier.app.data.datasource.LocalTaskDataSource
import com.quilterrier.app.data.datasource.LocalWeightDataSource
import com.quilterrier.app.data.datasource.PetDataSource
import com.quilterrier.app.data.datasource.ProductDataSource
import com.quilterrier.app.data.datasource.TaskDataSource
import com.quilterrier.app.data.datasource.WeightDataSource
import com.quilterrier.app.data.repository.BackupRepository
import com.quilterrier.app.data.repository.CategoryRepository
import com.quilterrier.app.data.repository.DirectoryRepository
import com.quilterrier.app.data.repository.EventRepository
import com.quilterrier.app.data.repository.PetRepository
import com.quilterrier.app.data.repository.ProductRepository
import com.quilterrier.app.data.repository.TaskRepository
import com.quilterrier.app.data.repository.WeightRepository
import org.koin.android.ext.koin.androidApplication
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/**
 * Koin DI module for the data layer.
 *
 * Registration order:
 *   1. DataSources — `factory` (created fresh each time, but Repositories are
 *      `single` so each DataSource is effectively created only once).
 *      **Must be registered under the interface type** so that Repository
 *      constructors (which take the interface) can be resolved by Koin.
 *   2. Repositories — `single` (process-scoped singletons).
 *   3. ViewModel — `viewModel` (lifecycle-scoped by AndroidX ViewModel machinery).
 *
 * Visibility: `internal` — only [com.quilterrier.app.QuilterrierApplication] (same
 * `:app` module) may reference this val.
 */
internal val appModule = module {

    // ── Database & DAO (NUEVO) ────────────────────────────────────────────────
    // Registramos la BD y el DAO para que BackupRepository pueda obtener el DAO
    single { AppDatabase.getDatabase(androidApplication()) }
    single { get<AppDatabase>().petDao() }

    // ── DataSources ───────────────────────────────────────────────────────────
    // Ahora podemos usar get() en lugar de llamar a AppDatabase manualmente cada vez

    factory<DirectoryDataSource> { LocalDirectoryDataSource(get()) }
    factory<ProductDataSource> { LocalProductDataSource(get()) }
    factory<PetDataSource> { LocalPetDataSource(get()) }
    factory<WeightDataSource> { LocalWeightDataSource(get()) }
    factory<CategoryDataSource> { LocalCategoryDataSource(get()) }
    factory<TaskDataSource> { LocalTaskDataSource(get()) }
    factory<EventDataSource> { LocalEventDataSource(get()) }

    // ── Repositories ──────────────────────────────────────────────────────────

    single { DirectoryRepository(get()) }
    single { ProductRepository(get()) }
    single { PetRepository(get()) }
    single { WeightRepository(get()) }
    single { CategoryRepository(get()) }
    single { TaskRepository(get(), androidApplication()) }
    single { EventRepository(get(), androidApplication()) }

    // Aquí Koin ya sabe resolver el primer get() porque registramos el PetDao arriba
    single { BackupRepository(get(), get(), get(), get()) }

    // ── ViewModel ─────────────────────────────────────────────────────────────
    viewModel { PetViewModel(androidApplication(), get(), get(), get(), get(), get(), get(), get(), get()) }
}