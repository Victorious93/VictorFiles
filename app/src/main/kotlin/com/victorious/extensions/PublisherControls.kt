package com.victorious.extensions

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.IOException

// Launchers and decisions live outside lazy rows. No keys or grants persist.
@Composable
internal fun publisherControls(items: List<Manifest>): @Composable () -> Unit {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var pins by remember(items) { mutableStateOf(emptyMap<String, ByteArray>()) }
    var choosing by remember(items) { mutableStateOf<String?>(null) }
    var candidate by remember(items) { mutableStateOf<ByteArray?>(null) }
    var active by remember(items) { mutableStateOf(false) }
    var verified by remember(items) { mutableStateOf(false) }
    var status by remember(items) { mutableStateOf("") }

    fun open(uri: Uri) = if (uri.scheme == "content") resolver.openInputStream(uri) ?: throw IOException()
        else throw IOException()

    val keyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) choosing = null
        else if (choosing != null) {
            active = true
            scope.launch {
                try {
                    candidate = runInterruptible(Dispatchers.IO) { boundedDocument(open(uri), 1024) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    choosing = null
                    status = "Cannot read public key. Select a DER public key up to 1 KiB."
                } finally { active = false }
            }
        }
    }
    val signedPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty() && items.isNotEmpty() && pins.size == items.size) {
            val keys = pins
            active = true
            verified = false
            scope.launch {
                try {
                    runInterruptible(Dispatchers.IO) {
                        require(uris.size == items.size * 2)
                        val sources = uris.map { uri ->
                            require(uri.scheme == "content")
                            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                                if (it.moveToFirst()) it.getString(0) else null
                            } ?: throw IOException()
                            PackageSource(name.lowercase()) { open(uri) }
                        }
                        checkPublishers(items, keys, sources)
                    }
                    verified = true
                    status = ""
                } catch (e: CancellationException) {
                    throw e
                } catch (_: java.security.GeneralSecurityException) {
                    status = "Signature or key rejected. Check the P-256 public key and signature."
                } catch (_: Exception) {
                    status = "Verification failed. Check file access, matching filenames, exact package bytes and signatures."
                } finally { active = false }
            }
        }
    }
    return {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(when {
                verified -> "Verified against selected keys"
                active -> "Reading files…"
                else -> "Publisher unverified"
            }, style = MaterialTheme.typography.titleMedium)
            Text("Trust applies only to this review. No permissions are granted.")
            if (status.isNotEmpty()) Text(status, color = MaterialTheme.colorScheme.error)
            for (pkg in items) {
                val pin = pins[pkg.id]
                if (pin == null) {
                    OutlinedButton(enabled = !active && choosing == null, onClick = {
                        choosing = pkg.id
                        status = ""
                        keyPicker.launch(arrayOf("*/*"))
                    }) { Text("Select public key · " + pkg.id) }
                } else {
                    Text(pkg.id + " · key SHA-256")
                    SelectionContainer { Text(publisherFingerprint(pin)) }
                    TextButton(enabled = !active, onClick = {
                        pins = pins - pkg.id
                        verified = false
                        status = "Key removed. Verify the full selection again."
                    }) { Text("Revoke trust for " + pkg.id) }
                }
            }
            if (items.isNotEmpty() && pins.size == items.size) {
                Text("Select all reviewed packages again with their matching .sig files, for example health.vext and health.vext.sig.")
                Button(enabled = !active, onClick = {
                    verified = false
                    status = ""
                    signedPicker.launch(arrayOf("*/*"))
                }) { Text("Verify signed files") }
            }
            val key = candidate
            val id = choosing
            if (key != null && id != null) {
                AlertDialog(onDismissRequest = { candidate = null; choosing = null },
                    title = { Text("Trust this key for this review?") },
                    text = {
                        Column {
                            Text(items.first().host + " · " + id)
                            Text("Compare this public key SHA-256 with the publisher through an independent trusted channel.")
                            SelectionContainer { Text(publisherFingerprint(key)) }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            pins = pins + (id to key)
                            candidate = null
                            choosing = null
                            verified = false
                        }) { Text("Fingerprint matches") }
                    },
                    dismissButton = { TextButton(onClick = { candidate = null; choosing = null }) { Text("Cancel") } }
                )
            }
        }
    }
}
