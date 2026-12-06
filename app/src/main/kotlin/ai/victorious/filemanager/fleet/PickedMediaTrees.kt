package ai.victorious.filemanager.fleet

import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants
import android.content.ContentResolver
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract

/**
 * Local adapter for an owner picker: use only its returned ACTION_OPEN_DOCUMENT_TREE result
 * after Android has persisted read access. This does not take or release permission and
 * deliberately registers no bridge operations. Keep one registry per application instance.
 */
internal fun pickedMediaTrees(resolver: ContentResolver): ScopedMediaFolderGrants<Uri> =
    ScopedMediaFolderGrants(
        monotonicMillis = SystemClock::elapsedRealtime,
        canReadTree = { uri ->
            val segments = uri.pathSegments
            uri.scheme == ContentResolver.SCHEME_CONTENT &&
                !uri.authority.isNullOrBlank() &&
                uri.query == null && uri.fragment == null &&
                segments.size == 2 && segments[0] == "tree" &&
                DocumentsContract.isTreeUri(uri) &&
                resolver.persistedUriPermissions.any { it.isReadPermission && it.uri == uri }
        },
    )
