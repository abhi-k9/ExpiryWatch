package io.github.abhik9.expirywatch.core.domain.usecase

import io.github.abhik9.expirywatch.core.common.diagnostics.EventLog
import io.github.abhik9.expirywatch.core.domain.backup.BackupCodec
import io.github.abhik9.expirywatch.core.domain.backup.BackupFormatException
import io.github.abhik9.expirywatch.core.domain.backup.BackupSnapshot
import io.github.abhik9.expirywatch.core.domain.repository.AutoBackupScheduler
import io.github.abhik9.expirywatch.core.domain.repository.BackupFolder
import io.github.abhik9.expirywatch.core.domain.repository.BackupRepository
import io.github.abhik9.expirywatch.core.domain.repository.DocumentStore
import io.github.abhik9.expirywatch.core.domain.repository.UserSettingsRepository
import io.github.abhik9.expirywatch.core.model.AutoBackupRun
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class BackupStats(
    val itemCount: Int,
    val categoryCount: Int,
    val locationCount: Int,
    val shoppingListCount: Int = 0,
    val shoppingItemCount: Int = 0,
)

sealed interface BackupResult {
    /** Room can commit the restore before DataStore fails to save the preferred aisle order. */
    data class Success(val stats: BackupStats, val aisleOrderWriteFailed: Boolean = false) : BackupResult

    /** The document couldn't be read or written. */
    data object IoError : BackupResult

    /** The document isn't a backup this version of the app can read. */
    data class InvalidFile(val reason: String) : BackupResult
}

/** Reads everything the user has entered, along with the settings that belong in a backup. */
private suspend fun BackupRepository.createSnapshot(settingsRepository: UserSettingsRepository): BackupSnapshot {
    val aisleOrder = settingsRepository.settings.first().shoppingAisleOrder
    return createSnapshot().let { it.copy(shopping = it.shopping?.copy(aisleOrder = aisleOrder)) }
}

/** Writes all of the user's data to the document at [uri][invoke]. */
class ExportBackupUseCase @Inject constructor(
    private val backupRepository: BackupRepository,
    private val documentStore: DocumentStore,
    private val settingsRepository: UserSettingsRepository,
    private val clock: Clock,
    private val log: EventLog,
) {
    suspend operator fun invoke(uri: String): BackupResult = try {
        val snapshot = backupRepository.createSnapshot(settingsRepository)
        documentStore.writeText(uri, BackupCodec.encode(snapshot, exportedAt = Instant.now(clock)))
        BackupResult.Success(snapshot.stats()).also { log.record { "backup: exported ${it.stats}" } }
    } catch (e: IOException) {
        log.record { "backup: export failed: ${e.javaClass.name}" }
        BackupResult.IoError
    }
}

/**
 * Replaces all of the user's data with the backup at [uri][invoke]. The file is fully read and
 * validated before anything is changed, so a bad file leaves the current data untouched.
 */
class ImportBackupUseCase @Inject constructor(
    private val backupRepository: BackupRepository,
    private val documentStore: DocumentStore,
    private val settingsRepository: UserSettingsRepository,
    private val log: EventLog,
) {
    suspend operator fun invoke(uri: String): BackupResult {
        val snapshot = try {
            BackupCodec.decode(documentStore.readText(uri))
        } catch (e: IOException) {
            log.record { "backup: import failed: ${e.javaClass.name}" }
            return BackupResult.IoError
        } catch (e: BackupFormatException) {
            log.record { "backup: import rejected: ${e.javaClass.name}" }
            return BackupResult.InvalidFile(e.message.orEmpty())
        }
        try {
            backupRepository.restore(snapshot)
        } catch (e: IOException) {
            log.record { "backup: restore failed: ${e.javaClass.name}" }
            return BackupResult.IoError
        }
        // Room has committed. A retry would replace the restored data a second time.
        try {
            snapshot.shopping?.let { settingsRepository.setShoppingAisleOrder(it.aisleOrder) }
        } catch (e: IOException) {
            log.record { "backup: imported data but could not save aisle order: ${e.javaClass.name}" }
            return BackupResult.Success(snapshot.stats(), aisleOrderWriteFailed = true)
        }
        return BackupResult.Success(snapshot.stats()).also { log.record { "backup: imported ${it.stats}" } }
    }
}

private fun BackupSnapshot.stats() = BackupStats(
    itemCount = items.size,
    categoryCount = categories.size,
    locationCount = locations.size,
    shoppingListCount = shopping?.lists?.size ?: 0,
    shoppingItemCount = shopping?.items?.size ?: 0,
)

/**
 * The weekly worker and Settings share one writer. Never overwrite a working backup on a retry.
 * Only prune older automatic files after the provider has closed the new one successfully.
 */
@Singleton
class RunAutoBackupUseCase @Inject constructor(
    private val backupRepository: BackupRepository,
    private val backupFolder: BackupFolder,
    private val settingsRepository: UserSettingsRepository,
    private val clock: Clock,
    private val log: EventLog,
) {
    /** Returns the result, or `null` while automatic backups are off. */
    suspend operator fun invoke(): BackupResult? = writer.withLock {
        try {
            val folder = settingsRepository.settings.first().autoBackupFolder ?: return@withLock null
            backUpTo(folder)
        } catch (e: IOException) {
            log.record { "backup: settings unavailable: ${e.javaClass.name}" }
            BackupResult.IoError
        }
    }

    private val writer = Mutex()

    private suspend fun backUpTo(folder: String): BackupResult {
        val now = Instant.now(clock)
        val result = try {
            val snapshot = backupRepository.createSnapshot(settingsRepository)
            val previous = backupFolder.fileNames(folder).filter(::isAutomaticBackup).sortedDescending()
            val fileName = nextFileName(LocalDate.now(clock), previous)
            backupFolder.write(folder, fileName, BackupCodec.encode(snapshot, now))
            // Always keep the file just written, even if the device clock moved backwards.
            val expired = previous.drop(KEEP_AUTO_BACKUPS - 1)
            if (expired.isNotEmpty()) backupFolder.deleteFiles(folder, expired)
            BackupResult.Success(snapshot.stats()).also { log.record { "backup: automatic backup done, ${it.stats}" } }
        } catch (e: IOException) {
            log.record { "backup: automatic backup failed: ${e.javaClass.name}" }
            BackupResult.IoError
        }
        settingsRepository.setLastAutoBackup(AutoBackupRun(at = now, failed = result !is BackupResult.Success))
        return result
    }

    companion object {
        /** How many automatic backups are kept in the folder. */
        const val KEEP_AUTO_BACKUPS = 5

        private val filePattern = Regex("""expirywatch-auto-backup-(\d{4}-\d{2}-\d{2})(?:_\d{6})?\.json""")

        private fun isAutomaticBackup(name: String): Boolean {
            val match = filePattern.matchEntire(name) ?: return false
            return try {
                LocalDate.parse(match.groupValues[1])
                true
            } catch (_: DateTimeParseException) {
                false
            }
        }

        // A fixed-width suffix keeps retries in chronological order under a filename sort.
        private fun nextFileName(date: LocalDate, newestFirst: List<String>): String {
            val prefix = "expirywatch-auto-backup-$date"
            val latest = newestFirst.firstOrNull { it.startsWith(prefix) } ?: return "$prefix.json"
            val sequence = latest.removeSuffix(".json").substringAfterLast('_', "0").toInt() + 1
            if (sequence > 999_999) throw IOException("Too many backups on the same day")
            return "${prefix}_${sequence.toString().padStart(6, '0')}.json"
        }
    }
}

/**
 * Starts automatic weekly backups to the folder at [uri][invoke], with one right away, or stops
 * them when it's `null`.
 */
class SetAutoBackupFolderUseCase @Inject constructor(
    private val settingsRepository: UserSettingsRepository,
    private val backupFolder: BackupFolder,
    private val scheduler: AutoBackupScheduler,
    private val runAutoBackup: RunAutoBackupUseCase,
) {
    /** Returns the result of the first backup, or `null` when turning them off. */
    suspend operator fun invoke(uri: String?): BackupResult? {
        val previous = settingsRepository.settings.first().autoBackupFolder
        if (uri != null) {
            try {
                backupFolder.keepAccess(uri)
            } catch (e: IOException) {
                return BackupResult.IoError
            }
        }
        try {
            settingsRepository.setAutoBackupFolder(uri)
        } catch (_: IOException) {
            // A failed settings write must leave only the original permission in place.
            if (uri != null && uri != previous) backupFolder.releaseAccess(uri)
            return BackupResult.IoError
        }
        if (previous != null && previous != uri) backupFolder.releaseAccess(previous)
        if (uri == null) {
            scheduler.cancel()
            return null
        }
        scheduler.scheduleWeekly()
        return runAutoBackup()
    }
}
