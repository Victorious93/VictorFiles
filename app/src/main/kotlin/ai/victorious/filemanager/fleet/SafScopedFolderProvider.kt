package ai.victorious.filemanager.fleet

import ai.victorious.filemanager.core.fleet.FolderReadCancellation
import ai.victorious.filemanager.core.fleet.ScopedFolderMetadata
import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.annotation.WorkerThread

/** Android provider adapter for local metadata only; never use the file manager's broad FileIo. */
internal class SafScopedFolderProvider(private val resolver: ContentResolver) : ScopedFolderMetadata.Provider<Uri> {
    override fun rootId(tree: Uri): String = DocumentsContract.getTreeDocumentId(tree)

    override fun supportsContainment(tree: Uri): Boolean = Build.VERSION.SDK_INT >= 29

    @WorkerThread
    override fun isDescendant(tree: Uri, parentId: String, childId: String): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, parentId)
        val child = DocumentsContract.buildDocumentUriUsingTree(tree, childId)
        return DocumentsContract.isChildDocument(resolver, parent, child)
    }

    @WorkerThread
    override fun children(
        tree: Uri,
        parentId: String,
        limit: Int,
        cancellation: FolderReadCancellation,
    ): List<ScopedFolderMetadata.Row> {
        val target = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val signal = CancellationSignal()
        return cancellation.onCancel(signal::cancel).use {
            val cursor = resolver.query(target, columns, null, null, null, signal) ?: error("No document cursor")
            cursor.use { rows ->
                val id = rows.getColumnIndexOrThrow(columns[0])
                val name = rows.getColumnIndexOrThrow(columns[1])
                val mime = rows.getColumnIndexOrThrow(columns[2])
                buildList {
                    var examined = 0
                    while (!cancellation.isCancelled && examined++ < limit && rows.moveToNext()) {
                        // Empty fields are intentionally rejected by policy; preserve row budget.
                        add(
                            ScopedFolderMetadata.Row(
                                rows.getString(id).orEmpty(), rows.getString(name).orEmpty(),
                                rows.getString(mime) == Document.MIME_TYPE_DIR,
                            ),
                        )
                    }
                }
            }
        }
    }
}
