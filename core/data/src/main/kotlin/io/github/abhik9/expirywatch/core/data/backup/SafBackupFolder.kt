package io.github.abhik9.expirywatch.core.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.abhik9.expirywatch.core.common.di.AppDispatcher
import io.github.abhik9.expirywatch.core.common.di.Dispatcher
import io.github.abhik9.expirywatch.core.data.accessDocument
import io.github.abhik9.expirywatch.core.data.documentUri
import io.github.abhik9.expirywatch.core.domain.backup.BackupCodec
import io.github.abhik9.expirywatch.core.domain.repository.BackupFolder
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** A folder picked through the Storage Access Framework, as a document tree. */
internal class SafBackupFolder @Inject constructor(
    @ApplicationContext private val context: Context,
    @Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) : BackupFolder {
    private val resolver get() = context.contentResolver

    override suspend fun keepAccess(folderUri: String) = withContext(ioDispatcher) {
        accessDocument { resolver.takePersistableUriPermission(folderUri.documentUri(), ACCESS) }
    }

    override suspend fun releaseAccess(folderUri: String) = withContext(ioDispatcher) {
        try {
            accessDocument { resolver.releasePersistableUriPermission(folderUri.documentUri(), ACCESS) }
        } catch (_: IOException) {
            // The access was already gone, e.g. revoked by the user.
        }
    }

    override suspend fun write(folderUri: String, fileName: String, text: String) = withContext(ioDispatcher) {
        accessDocument {
            val tree = folderUri.documentUri()
            val document = DocumentsContract.createDocument(resolver, tree.root(), BackupCodec.MIME_TYPE, fileName)
                ?: throw IOException("Cannot create backup")
            try {
                accessDocument {
                    val stream = resolver.openOutputStream(document, "w") ?: throw IOException("Cannot open backup")
                    stream.bufferedWriter().use { it.write(text) }
                }
            } catch (failure: Exception) {
                // Only this invocation's new, incomplete document is safe to discard.
                try {
                    DocumentsContract.deleteDocument(resolver, document)
                } catch (cleanup: Exception) {
                    failure.addSuppressed(cleanup)
                }
                throw failure
            }
        }
    }

    override suspend fun fileNames(folderUri: String): List<String> = withContext(ioDispatcher) {
        accessDocument { children(folderUri.documentUri()).keys.toList() }
    }

    override suspend fun deleteFiles(folderUri: String, names: List<String>) = withContext(ioDispatcher) {
        accessDocument {
            // A single query covers the entire rotation, even after a long gap between backups.
            val documents = children(folderUri.documentUri())
            for (name in names) {
                val document = documents[name] ?: continue
                if (!DocumentsContract.deleteDocument(resolver, document)) throw IOException("Cannot delete backup")
            }
        }
    }

    // Exclude directories even if the user happens to name one like an automatic backup.
    private fun children(tree: Uri): Map<String, Uri> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(
            tree,
            DocumentsContract.getTreeDocumentId(tree),
        )
        val cursor = resolver.query(
            children,
            arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE),
            null,
            null,
            null,
        )
            ?: throw IOException("Cannot list backup folder")
        return cursor.use {
            buildMap {
                while (it.moveToNext()) {
                    val id = it.getString(0) ?: continue
                    val name = it.getString(1) ?: continue
                    val type = it.getString(2) ?: continue
                    if (type != Document.MIME_TYPE_DIR) {
                        put(name, DocumentsContract.buildDocumentUriUsingTree(tree, id))
                    }
                }
            }
        }
    }

    private fun Uri.root(): Uri = DocumentsContract.buildDocumentUriUsingTree(
        this,
        DocumentsContract.getTreeDocumentId(this),
    )

    private companion object {
        const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
