package ai.victorious.filemanager.share

import ai.victorious.filemanager.core.share.ShareIntake
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.lifecycleScope

/**
 * "Share to VictorFiles": accepts ACTION_SEND / ACTION_SEND_MULTIPLE, asks the user to pick a
 * destination folder (Storage Access Framework tree), then copies each shared item into it with a
 * sanitised, collision-free name (the naming logic is the unit-tested [ShareIntake] in :core).
 * No UI of its own beyond the system folder picker and a result toast.
 */
class ShareReceiverActivity : ComponentActivity() {
    private var pending: List<Uri> = emptyList()

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree == null) { finish(); return@registerForActivityResult }
        // This one-time save does not need permanent access to the selected folder.
        copyInto(tree)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pending = runCatching { extractUris(intent) }.getOrDefault(emptyList())
        if (pending.isEmpty()) {
            Toast.makeText(this, "No authorized shared files (maximum 100 per selection)", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        if (savedInstanceState == null) pickFolder.launch(null)
    }

    private fun extractUris(intent: Intent?): List<Uri> {
        intent ?: return emptyList()
        val selected = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.parcelableExtra<Uri>(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> intent.parcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> emptyList()
        }
        val unique = selected.distinct()
        if (unique.size > ShareIntake.MAX_SHARED_ITEMS || unique.any { !mayReadShared(it) }) return emptyList()
        return unique
    }

    private fun mayReadShared(uri: Uri): Boolean {
        if (uri.scheme != "content" || uri.authority.isNullOrBlank()) return false
        // Do not use our broader file-manager privileges to read a URI another app supplied.
        val source = packageManager.resolveContentProvider(uri.authority!!, 0)
        if (source?.applicationInfo?.uid == Process.myUid()) return false
        return checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
    }

    private fun copyInto(treeUri: Uri) {
        val dir = DocumentFile.fromTreeUri(this, treeUri)
        if (dir == null || !dir.canWrite()) {
            Toast.makeText(this, "Cannot write to that folder", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        lifecycleScope.launch {
            val saved = try {
                withContext(Dispatchers.IO) {
                    var ok = 0
                    val taken = dir.listFiles().mapNotNull { it.name }.toMutableSet()
                    for (uri in pending) {
                        coroutineContext.ensureActive()
                        if (!mayReadShared(uri)) continue
                        var target: DocumentFile? = null
                        try {
                            val name = ShareIntake.resolve(displayName(uri), taken)
                            val mime = contentResolver.getType(uri) ?: "application/octet-stream"
                            val created = dir.createFile(mime, name) ?: continue
                            target = created
                            ShareIntake.copyContent(
                                { contentResolver.openInputStream(uri) },
                                { contentResolver.openOutputStream(created.uri) },
                            )
                            coroutineContext.ensureActive()
                            taken.add(name)
                            created.name?.let { taken.add(it) }
                            ok++
                        } catch (e: CancellationException) {
                            runCatching { target?.delete() }
                            throw e
                        } catch (_: Exception) {
                            runCatching { target?.delete() }
                        }
                    }
                    ok
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(this@ShareReceiverActivity, "Could not access the chosen folder", Toast.LENGTH_LONG).show()
                finish()
                return@launch
            }
            Toast.makeText(this@ShareReceiverActivity, "Saved $saved of ${pending.size} item(s)", Toast.LENGTH_LONG).show()
            setResult(if (saved == pending.size) Activity.RESULT_OK else Activity.RESULT_CANCELED)
            finish()
        }
    }

    private fun displayName(uri: Uri): String? {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) c.getString(idx) else null
                } else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }
}

@Suppress("DEPRECATION")
private inline fun <reified T : android.os.Parcelable> Intent.parcelableExtra(key: String): T? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) getParcelableExtra(key, T::class.java)
    else getParcelableExtra(key) as? T

@Suppress("DEPRECATION")
private inline fun <reified T : android.os.Parcelable> Intent.parcelableArrayListExtra(key: String): ArrayList<T>? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) getParcelableArrayListExtra(key, T::class.java)
    else getParcelableArrayListExtra(key)
