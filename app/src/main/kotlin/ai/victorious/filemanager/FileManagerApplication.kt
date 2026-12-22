package ai.victorious.filemanager

import ai.victorious.filemanager.core.bookmarks.BookmarkStore
import ai.victorious.filemanager.core.fleet.BridgeExecutor
import ai.victorious.filemanager.core.fleet.CallerPolicy
import ai.victorious.filemanager.core.fs.FileIo
import ai.victorious.filemanager.core.fs.NioFileIo
import ai.victorious.filemanager.core.ops.OperationQueue
import ai.victorious.filemanager.core.search.FileIndex
import ai.victorious.filemanager.core.search.FileSearch
import ai.victorious.filemanager.ui.theme.ThemeSettings
import ai.victorious.filemanager.core.trash.TrashStore
import ai.victorious.filemanager.fleet.FleetSettings
import ai.victorious.filemanager.priv.EscalatingFileIo
import ai.victorious.filemanager.priv.PrivilegeManager
import ai.victorious.filemanager.priv.PrivilegeSettings
import ai.victorious.filemanager.priv.ShizukuController
import ai.victorious.filemanager.core.net.CompositeFileIo
import ai.victorious.filemanager.net.ConnectionRepository
import ai.victorious.filemanager.net.WifiTransferController
import ai.victorious.filemanager.net.ServerModeController
import ai.victorious.filemanager.terminal.TerminalSessionManager
import ai.victorious.filemanager.plugins.PluginRepository
import ai.victorious.filemanager.secure.SecureFolderManager
import ai.victorious.filemanager.media.ThumbnailLoader
import ai.victorious.filemanager.core.javadec.DecompileService
import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import java.io.File
import java.security.SecureRandom

class FileManagerApplication : Application() {
    lateinit var normalIo: NioFileIo
        private set
    lateinit var io: FileIo
        private set
    lateinit var trash: TrashStore
        private set
    lateinit var bookmarks: BookmarkStore
        private set
    lateinit var queue: OperationQueue
        private set
    lateinit var search: FileSearch
        private set
    lateinit var index: FileIndex
        private set
    lateinit var themeSettings: ThemeSettings
        private set
    lateinit var fleetTheme: ai.victorious.filemanager.ui.theme.fleet.FleetThemeClient
        private set
    fun isFleetThemeReady() = ::fleetTheme.isInitialized
    lateinit var nodeId: String
        private set
    lateinit var bridge: BridgeExecutor
        private set
    lateinit var confirmations: ai.victorious.filemanager.core.fleet.ConfirmationBroker
        private set
    lateinit var configBackup: ai.victorious.filemanager.core.fleet.NodeConfigBackup
        private set
    private val fleetCallerPolicy by lazy { CallerPolicy(certPins = CallerPolicy.parsePins(BuildConfig.FLEET_CALLER_CERT_PINS)) }
    internal val scopedReadWorker = ai.victorious.filemanager.core.fleet.ScopedReadWorker()
    internal val localMediaFolders by lazy {
        ai.victorious.filemanager.fleet.LocalMediaFolders(this, fleetCallerPolicy)
    }
    lateinit var fleetSettings: FleetSettings
        private set
    lateinit var privilegeSettings: PrivilegeSettings
        private set
    lateinit var privilege: PrivilegeManager
        private set

    /** Copy/move/delete that failed only for lack of Root/Shizuku; resumed by a tap on the banner. */
    val pendingElevated = ai.victorious.filemanager.core.priv.PendingElevatedOps()
    lateinit var shizuku: ShizukuController
        private set
    lateinit var terminals: TerminalSessionManager
        private set
    lateinit var connections: ConnectionRepository
        private set
    /** My PC (victorpc) profiles and SFTP sessions, see docs/MYPC.md. */
    lateinit var myPc: ai.victorious.filemanager.mypc.MyPcRepository
        private set
    /** Saved archive passwords (Keystore-encrypted, noBackupFilesDir). Created lazily; main-thread safe to read the reference only. */
    val archivePasswords: ai.victorious.filemanager.core.archive.ArchivePasswordStore by lazy {
        ai.victorious.filemanager.archive.ArchivePasswords.create(this)
    }
    lateinit var wifiTransfer: WifiTransferController
        private set
    lateinit var serverMode: ServerModeController
        private set
    lateinit var plugins: PluginRepository
        private set
    lateinit var secureFolder: SecureFolderManager
        private set
    lateinit var thumbnails: ThumbnailLoader
        private set
    lateinit var decompiler: DecompileService
        private set

    @OptIn(markerClass = [UnstableApi::class])
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) enableDebugStrictMode()
        privilegeSettings = PrivilegeSettings(this)
        shizuku = ShizukuController(this).also { it.start() }
        privilege = PrivilegeManager(privilegeSettings, shizuku)
        normalIo = NioFileIo()
        connections = ConnectionRepository(this)
        myPc = ai.victorious.filemanager.mypc.MyPcRepository(this)
        val escalating = EscalatingFileIo(normalIo, privilege)
        io = CompositeFileIo(
            local = escalating,
            backends = { id ->
                if (id.startsWith(ai.victorious.filemanager.core.mypc.MyPcIds.CONNECTION_PREFIX)) myPc.backendOrNull(id)
                else connections.backendOrNull(id)
            },
            listConnections = { connections.list() + myPc.asConnections() },
        )
        // Shared storage: trash payloads stay on the same volume ($ext/.victorious-trash/items)
        // so deleting a 4 GB video is a rename, not a copy into internal storage. The index
        // (JSON metadata) stays in app-private filesDir.
        val ext = android.os.Environment.getExternalStorageDirectory().absolutePath
        trash = TrashStore(
            io,
            File(filesDir, "trash").absolutePath,
            payloadDirFor = { p -> if (p == ext || p.startsWith("$ext/")) "$ext/.victorious-trash/items" else null },
        )
        bookmarks = BookmarkStore(File(filesDir, "bookmarks.json").absolutePath)
        queue = OperationQueue(io, trash)
        search = FileSearch(io)
        index = FileIndex(normalIo)
        themeSettings = ThemeSettings(this)
        fleetTheme = ai.victorious.filemanager.ui.theme.fleet.FleetThemeClient(this).also { it.start() }
        nodeId = loadOrCreateNodeId()
        fleetSettings = FleetSettings(this)
        terminals = TerminalSessionManager(privilege)
        wifiTransfer = WifiTransferController(io)
        serverMode = ServerModeController(wifiTransfer)
        // The built-in third-party AI assistant was removed (DroidCommand AI is the only AI that connects).
        // Earlier versions kept its endpoint and API key here; do not leave that secret on the device.
        runCatching { deleteSharedPreferences("fm_ai_settings") }
        plugins = PluginRepository(this, privilege)
        secureFolder = SecureFolderManager(this)
        thumbnails = ThumbnailLoader(cacheDir)
        decompiler = DecompileService(File(cacheDir, "javacache"))
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        confirmations = ai.victorious.filemanager.core.fleet.ConfirmationBroker(
            schedule = { d, block -> mainHandler.postDelayed(block, d) },
        )
        val notifier = ai.victorious.filemanager.fleet.RemoteConfirmNotifier(this)
        confirmations.addListener { list -> mainHandler.post { notifier.onPending(list) } }
        configBackup = ai.victorious.filemanager.core.fleet.NodeConfigBackup(
            packageName = packageName,
            sourceNodeRef = nodeId,
            store = ai.victorious.filemanager.fleet.AppConfigStore(this, bookmarks, fleetSettings) { themeSettings.reload() },
            aead = runCatching { ai.victorious.filemanager.fleet.BackupKeystore.aead() }.getOrNull(),
            sensitivePathPrefixes = listOf(dataDir.absolutePath, noBackupFilesDir.absolutePath, filesDir.absolutePath) +
                listOfNotNull(getExternalFilesDir(null)?.parentFile?.absolutePath),
        )
        bridge = BridgeExecutor(
            nodeId = nodeId,
            policy = fleetCallerPolicy,
            externalControlEnabled = fleetSettings::isExternalControlEnabled,
            packageName = packageName,
            shizukuState = { shizuku.state.value },
            configBackup = configBackup,
            // UNIFIED_BACKUP default: remote callers can never export/import settings.
            configRemoteAllowed = false,
            confirmationBroker = confirmations,
            extraOps = listOf(localMediaFolders.discoveryOp, localMediaFolders.listingOp, localMediaFolders.reviewOp),
            scopedReads = scopedReadWorker,
            scopedDeliveryAllowed = localMediaFolders::mayDeliver,
            // Media Pro player; idle -> no_session. Keyboard debug (pinned) is scoped to media.*.
            media = ai.victorious.filemanager.media.MediaProEngine.also { it.init(this) },
        )
    }

    /**
     * Debug builds only: log (never crash on) StrictMode violations so device/emulator runs
     * surface main-thread disk/network IO and leaked closeables in logcat (tag StrictMode).
     */
    private fun enableDebugStrictMode() {
        android.os.StrictMode.setThreadPolicy(
            android.os.StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build(),
        )
        android.os.StrictMode.setVmPolicy(
            android.os.StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedRegistrationObjects()
                .detectActivityLeaks()
                .detectFileUriExposure()
                .penaltyLog()
                .build(),
        )
    }

    private fun loadOrCreateNodeId(): String {
        val prefs = getSharedPreferences("fleet", MODE_PRIVATE)
        val existing = prefs.getString("node_id", null)
        if (!existing.isNullOrBlank()) return existing
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        val id = "fm-" + bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString("node_id", id).apply()
        return id
    }
}
