package ai.victorious.filemanager.fleet

import ai.victorious.filemanager.core.fleet.ScopedMediaFolderGrants
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import android.provider.DocumentsContract

/** Only explicit Android permission for an exact tree counts, not broad storage access. */
internal fun pickedMediaTrees(context: Context): ScopedMediaFolderGrants<Uri> =
    ScopedMediaFolderGrants(
        monotonicMillis = SystemClock::elapsedRealtime,
        canReadTree = { uri ->
            val segments = uri.pathSegments
            uri.scheme == ContentResolver.SCHEME_CONTENT &&
                !uri.authority.isNullOrBlank() &&
                uri.query == null && uri.fragment == null &&
                segments.size == 2 && segments[0] == "tree" &&
                DocumentsContract.isTreeUri(uri) &&
                context.checkUriPermission(
                    uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION,
                ) == PackageManager.PERMISSION_GRANTED
        },
    )
