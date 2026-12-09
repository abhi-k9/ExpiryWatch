package io.github.abhik9.expirywatch.core.data.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import io.github.abhik9.expirywatch.core.common.diagnostics.DiagnosticsSection
import io.github.abhik9.expirywatch.core.data.DataDiagnosticsSection
import io.github.abhik9.expirywatch.core.data.backup.SafBackupFolder
import io.github.abhik9.expirywatch.core.data.backup.WorkManagerAutoBackupScheduler
import io.github.abhik9.expirywatch.core.data.repository.ContentResolverDocumentStore
import io.github.abhik9.expirywatch.core.data.repository.DataStoreUserSettingsRepository
import io.github.abhik9.expirywatch.core.data.repository.OpenFoodFactsProductCatalog
import io.github.abhik9.expirywatch.core.data.repository.RoomBackupRepository
import io.github.abhik9.expirywatch.core.data.repository.RoomCategoryRepository
import io.github.abhik9.expirywatch.core.data.repository.RoomCustomGroupRepository
import io.github.abhik9.expirywatch.core.data.repository.RoomItemRepository
import io.github.abhik9.expirywatch.core.data.repository.RoomProductHistoryRepository
import io.github.abhik9.expirywatch.core.data.repository.RoomShoppingRepository
import io.github.abhik9.expirywatch.core.data.repository.RoomStorageLocationRepository
import io.github.abhik9.expirywatch.core.domain.repository.AutoBackupScheduler
import io.github.abhik9.expirywatch.core.domain.repository.BackupFolder
import io.github.abhik9.expirywatch.core.domain.repository.BackupRepository
import io.github.abhik9.expirywatch.core.domain.repository.CategoryRepository
import io.github.abhik9.expirywatch.core.domain.repository.CustomGroupRepository
import io.github.abhik9.expirywatch.core.domain.repository.DocumentStore
import io.github.abhik9.expirywatch.core.domain.repository.ItemRepository
import io.github.abhik9.expirywatch.core.domain.repository.ProductCatalog
import io.github.abhik9.expirywatch.core.domain.repository.ProductHistoryRepository
import io.github.abhik9.expirywatch.core.domain.repository.ShoppingRepository
import io.github.abhik9.expirywatch.core.domain.repository.StorageLocationRepository
import io.github.abhik9.expirywatch.core.domain.repository.UserSettingsRepository

/**
 * Connects the domain's repository interfaces to Android storage, scheduling and network adapters.
 * When tracing a use case, find its constructor's interface here to locate the production implementation.
 */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class DataModule {
    @Binds
    abstract fun bindsItemRepository(repository: RoomItemRepository): ItemRepository

    @Binds
    abstract fun bindsCategoryRepository(repository: RoomCategoryRepository): CategoryRepository

    @Binds
    abstract fun bindsStorageLocationRepository(repository: RoomStorageLocationRepository): StorageLocationRepository

    @Binds
    abstract fun bindsCustomGroupRepository(repository: RoomCustomGroupRepository): CustomGroupRepository

    @Binds
    abstract fun bindsProductHistoryRepository(repository: RoomProductHistoryRepository): ProductHistoryRepository

    @Binds
    abstract fun bindsShoppingRepository(repository: RoomShoppingRepository): ShoppingRepository

    @Binds
    abstract fun bindsProductCatalog(catalog: OpenFoodFactsProductCatalog): ProductCatalog

    @Binds
    abstract fun bindsBackupRepository(repository: RoomBackupRepository): BackupRepository

    @Binds
    abstract fun bindsDocumentStore(store: ContentResolverDocumentStore): DocumentStore

    @Binds
    abstract fun bindsBackupFolder(folder: SafBackupFolder): BackupFolder

    @Binds
    abstract fun bindsAutoBackupScheduler(scheduler: WorkManagerAutoBackupScheduler): AutoBackupScheduler

    @Binds
    abstract fun bindsUserSettingsRepository(repository: DataStoreUserSettingsRepository): UserSettingsRepository

    @Binds
    @IntoSet
    abstract fun bindsDataDiagnosticsSection(section: DataDiagnosticsSection): DiagnosticsSection
}
