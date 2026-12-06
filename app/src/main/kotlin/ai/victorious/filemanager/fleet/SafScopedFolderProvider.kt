package ai.victorious.filemanager.fleet

import ai.victorious.filemanager.core.fleet.ScopedFolderMetadata
import android.content.ContentResolver
import android.net.Uri
import android.os.Build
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
    override fun children(tree: Uri, parentId: String, limit: Int): List<ScopedFolderMetadata.Row> {
        val target = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val cursor = resolver.query(target, columns, null, null, null) ?: error("No document cursor")
        return cursor.use {
            val id = it.getColumnIndexOrThrow(columns[0])
            val name = it.getColumnIndexOrThrow(columns[1])
            val mime = it.getColumnIndexOrThrow(columns[2])
            buildList {
                var examined = 0
                while (examined++ < limit && it.moveToNext()) {
                    // Empty fields are intentionally rejected by policy; preserve row budget.
                    add(
                        ScopedFolderMetadata.Row(
                            it.getString(id).orEmpty(), it.getString(name).orEmpty(),
                            it.getString(mime) == Document.MIME_TYPE_DIR,
                        ),
                    )
                }
            }
        }
    }
}
