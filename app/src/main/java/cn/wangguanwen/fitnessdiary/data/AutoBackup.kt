package cn.wangguanwen.fitnessdiary.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import cn.wangguanwen.fitnessdiary.FitnessDiaryApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipInputStream

data class AutoBackupConfig(
    val enabled: Boolean = false,
    val treeUri: String? = null,
    val folderLabel: String = "",
    val hour: Int = 22,
    val minute: Int = 0,
    val lastBackupFingerprint: String? = null,
    val lastBackupTreeUri: String? = null,
    val lastBackupFileName: String? = null,
    val lastBackupAtMillis: Long = 0L,
    val lastCheckDate: String? = null,
    val lastStatus: String = "",
    val lastError: String? = null,
) {
    val formattedTime: String get() = String.format(Locale.US, "%02d:%02d", hour, minute)
    val hasFolder: Boolean get() = !treeUri.isNullOrBlank()
}

enum class AutoBackupTrigger { SCHEDULED, CATCH_UP, MANUAL }

sealed class AutoBackupOutcome {
    data class BackedUp(val fileName: String, val deletedOldCount: Int) : AutoBackupOutcome()
    data object SkippedEmpty : AutoBackupOutcome()
    data class SkippedUnchanged(val existingFileName: String) : AutoBackupOutcome()
    data object SkippedNotConfigured : AutoBackupOutcome()
    data class Failed(val message: String) : AutoBackupOutcome()
}

data class BackupEntry(val id: String, val name: String, val size: Long)

interface BackupDirectory {
    fun listFiles(): List<BackupEntry>
    fun createFile(displayName: String): BackupEntry
    fun openOutputStream(entry: BackupEntry): OutputStream
    fun openInputStream(entry: BackupEntry): InputStream
    fun delete(entry: BackupEntry): Boolean
}

class FileBackupDirectory(private val dir: File) : BackupDirectory {
    override fun listFiles(): List<BackupEntry> {
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles().orEmpty()
            .filter { it.isFile }
            .map { BackupEntry(id = it.name, name = it.name, size = it.length()) }
    }

    override fun createFile(displayName: String): BackupEntry {
        if (!dir.exists() && !dir.mkdirs()) throw IOException("无法创建备份目录")
        val target = File(dir, displayName)
        if (!target.exists() && !target.createNewFile()) throw IOException("无法新建备份文件")
        return BackupEntry(id = target.name, name = target.name, size = target.length())
    }

    override fun openOutputStream(entry: BackupEntry): OutputStream = File(dir, entry.id).outputStream()
    override fun openInputStream(entry: BackupEntry): InputStream = File(dir, entry.id).inputStream()
    override fun delete(entry: BackupEntry): Boolean = File(dir, entry.id).delete()
}

class SafBackupDirectory(private val context: Context, private val treeUri: Uri) : BackupDirectory {
    private val resolver = context.contentResolver
    private val treeDocId: String = DocumentsContract.getTreeDocumentId(treeUri)
    private val parentUri: Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
    private val childrenUri: Uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)

    override fun listFiles(): List<BackupEntry> {
        val result = mutableListOf<BackupEntry>()
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        try {
            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                while (cursor.moveToNext()) {
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else null
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    val id = if (idCol >= 0) cursor.getString(idCol) else continue
                    val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                    val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                    result += BackupEntry(id = id, name = name, size = size)
                }
            } ?: throw IOException("无法读取备份目录")
        } catch (error: SecurityException) {
            throw SecurityException("备份文件夹权限已失效，请重新选择", error)
        }
        return result
    }

    override fun createFile(displayName: String): BackupEntry {
        val createdUri = try {
            DocumentsContract.createDocument(resolver, parentUri, "application/zip", displayName)
        } catch (error: SecurityException) {
            throw SecurityException("备份文件夹权限已失效，请重新选择", error)
        } ?: throw IOException("无法在所选目录创建备份文件")
        val docId = DocumentsContract.getDocumentId(createdUri)
        val actualName = queryDisplayName(createdUri) ?: displayName
        return BackupEntry(id = docId, name = actualName, size = 0L)
    }

    override fun openOutputStream(entry: BackupEntry): OutputStream {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, entry.id)
        return resolver.openOutputStream(docUri, "wt") ?: throw IOException("无法写入备份文件")
    }

    override fun openInputStream(entry: BackupEntry): InputStream {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, entry.id)
        return resolver.openInputStream(docUri) ?: throw IOException("无法校验备份文件")
    }

    override fun delete(entry: BackupEntry): Boolean {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, entry.id)
        return runCatching { DocumentsContract.deleteDocument(resolver, docUri) }.getOrDefault(false)
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
}

private class CountingOutputStream(private val delegate: OutputStream) : OutputStream() {
    var bytesWritten: Long = 0L; private set
    override fun write(b: Int) { delegate.write(b); bytesWritten++ }
    override fun write(b: ByteArray, off: Int, len: Int) { delegate.write(b, off, len); bytesWritten += len }
    override fun flush() { delegate.flush() }
    override fun close() { delegate.close() }
}

class AutoBackupManager(private val context: Context, private val backups: BackupManager) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val runMutex = Mutex()
    private val _state = MutableStateFlow(readConfig())
    val state: StateFlow<AutoBackupConfig> = _state.asStateFlow()

    fun currentConfig(): AutoBackupConfig {
        val latest = readConfig()
        _state.value = latest
        return latest
    }

    fun selectFolder(treeUri: Uri): AutoBackupConfig {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(treeUri, flags) }
        val label = formatTreeLabel(treeUri)
        val updated = updateConfig { current ->
            val folderChanged = current.treeUri != treeUri.toString()
            current.copy(
                treeUri = treeUri.toString(),
                folderLabel = label,
                lastError = null,
                lastCheckDate = if (folderChanged) null else current.lastCheckDate,
            )
        }
        syncSchedule(updated)
        return updated
    }

    fun setEnabled(enabled: Boolean): AutoBackupConfig {
        val updated = updateConfig { current ->
            current.copy(
                enabled = enabled,
                lastError = if (!enabled) null else current.lastError,
            )
        }
        syncSchedule(updated)
        return updated
    }

    fun setTime(hour: Int, minute: Int, now: ZonedDateTime = ZonedDateTime.now()): AutoBackupConfig {
        val clampedHour = hour.coerceIn(0, 23)
        val clampedMinute = minute.coerceIn(0, 59)
        val updated = updateConfig { current ->
            val today = now.toLocalDate().toString()
            val targetTime = LocalTime.of(clampedHour, clampedMinute)
            val resetTodayCheck = current.lastCheckDate == today && targetTime.isAfter(now.toLocalTime())
            current.copy(
                hour = clampedHour,
                minute = clampedMinute,
                lastCheckDate = if (resetTodayCheck) null else current.lastCheckDate,
                lastError = null,
            )
        }
        syncSchedule(updated)
        return updated
    }

    fun syncSchedule(config: AutoBackupConfig = currentConfig(), now: ZonedDateTime = ZonedDateTime.now()) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = alarmPendingIntent(context)
        if (!config.enabled || !config.hasFolder) {
            alarmManager.cancel(intent)
            return
        }
        val triggerMillis = nextTriggerTime(config.hour, config.minute, now).toInstant().toEpochMilli()
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, intent)
    }

    suspend fun runCatchUpIfNeeded(now: ZonedDateTime = ZonedDateTime.now()): AutoBackupOutcome? {
        val config = currentConfig()
        if (!shouldRunCatchUp(config, now)) return null
        return runBackup(AutoBackupTrigger.CATCH_UP, now)
    }

    suspend fun runBackup(
        trigger: AutoBackupTrigger,
        now: ZonedDateTime = ZonedDateTime.now(),
        directoryOverride: BackupDirectory? = null,
    ): AutoBackupOutcome = runMutex.withLock {
        val config = currentConfig()
        val directory = directoryOverride ?: run {
            val rawUri = config.treeUri
            if (rawUri.isNullOrBlank()) return@withLock AutoBackupOutcome.SkippedNotConfigured
            val uri = Uri.parse(rawUri)
            if (!hasPersistedAccess(context, uri)) {
                val message = "备份文件夹权限已失效，请重新选择"
                updateConfig { it.copy(lastError = message, lastStatus = "${formatShortTime(now)} $message") }
                return@withLock AutoBackupOutcome.Failed(message)
            }
            SafBackupDirectory(context, uri)
        }
        val today = now.toLocalDate().toString()
        val timeLabel = formatShortTime(now)
        try {
            val snapshot = backups.contentSnapshot()
            if (snapshot.isEmpty) {
                updateConfig {
                    it.copy(
                        lastCheckDate = if (trigger != AutoBackupTrigger.MANUAL) today else it.lastCheckDate,
                        lastError = null,
                        lastStatus = "$timeLabel 当前无记录，已跳过备份以保护旧文件",
                    )
                }
                return@withLock AutoBackupOutcome.SkippedEmpty
            }
            val existingBefore = directory.listFiles().filter { isAutoBackupFileName(it.name) }
            val hasValidExisting = existingBefore.any { it.size > 0L }
            val sameFolder = directoryOverride != null || config.lastBackupTreeUri == config.treeUri
            if (hasValidExisting && sameFolder && config.lastBackupFingerprint == snapshot.fingerprint) {
                val keptName = existingBefore.first { it.size > 0L }.name
                updateConfig {
                    it.copy(
                        lastCheckDate = if (trigger != AutoBackupTrigger.MANUAL) today else it.lastCheckDate,
                        lastError = null,
                        lastStatus = "$timeLabel 无新改动，保留已有备份",
                    )
                }
                return@withLock AutoBackupOutcome.SkippedUnchanged(keptName)
            }

            // 先完整写入并校验新压缩包，确认无误后再删除旧自动备份包，防止中途失败导致数据丢失。
            val fileName = autoBackupFileName(now)
            val created = directory.createFile(fileName)
            val exportedFingerprint: String
            try {
                val writtenBytes: Long
                val counter = CountingOutputStream(directory.openOutputStream(created))
                counter.use { out ->
                    exportedFingerprint = backups.exportToWithFingerprint(out)
                    out.flush()
                    writtenBytes = out.bytesWritten
                }
                if (writtenBytes <= 0L) throw IOException("新备份文件写入为空")
                verifyBackupZip(directory, created)
            } catch (error: Exception) {
                runCatching { directory.delete(created) }
                throw error
            }

            val candidates = (existingBefore + runCatching { directory.listFiles() }.getOrDefault(emptyList()))
                .distinctBy { it.id }
                .filter { it.id != created.id && isAutoBackupFileName(it.name) }
            var deletedCount = 0
            candidates.forEach { old ->
                if (runCatching { directory.delete(old) }.getOrDefault(false)) deletedCount++
            }

            updateConfig {
                it.copy(
                    lastBackupFingerprint = exportedFingerprint,
                    lastBackupTreeUri = config.treeUri,
                    lastBackupFileName = created.name,
                    lastBackupAtMillis = now.toInstant().toEpochMilli(),
                    lastCheckDate = today,
                    lastError = null,
                    lastStatus = "$timeLabel 已完成自动备份",
                )
            }
            AutoBackupOutcome.BackedUp(created.name, deletedCount)
        } catch (error: SecurityException) {
            val message = error.message ?: "备份文件夹权限已失效，请重新选择"
            updateConfig { it.copy(lastError = message, lastStatus = "$timeLabel 失败：$message") }
            AutoBackupOutcome.Failed(message)
        } catch (error: Exception) {
            val message = when (error) {
                is IOException -> error.message?.takeIf { it.isNotBlank() } ?: "目录写入失败，请检查剩余空间或重新选择文件夹"
                else -> error.message ?: "自动备份未完成"
            }
            updateConfig { it.copy(lastError = message, lastStatus = "$timeLabel 失败：$message") }
            AutoBackupOutcome.Failed(message)
        }
    }

    private fun verifyBackupZip(directory: BackupDirectory, entry: BackupEntry) {
        directory.openInputStream(entry).use { input ->
            ZipInputStream(input.buffered()).use { zip ->
                val first = zip.nextEntry ?: throw IOException("新备份文件结构不完整")
                if (first.name != "manifest.json") throw IOException("新备份缺少清单文件")
                val bytes = zip.readBytes()
                val manifest = JSONObject(bytes.toString(Charsets.UTF_8))
                if (manifest.optString("format") != "fitness-diary-backup") {
                    throw IOException("新备份清单校验失败")
                }
            }
        }
    }

    private fun readConfig(): AutoBackupConfig = AutoBackupConfig(
        enabled = prefs.getBoolean(KEY_ENABLED, false),
        treeUri = prefs.getString(KEY_TREE_URI, null),
        folderLabel = prefs.getString(KEY_FOLDER_LABEL, "") ?: "",
        hour = prefs.getInt(KEY_HOUR, 22).coerceIn(0, 23),
        minute = prefs.getInt(KEY_MINUTE, 0).coerceIn(0, 59),
        lastBackupFingerprint = prefs.getString(KEY_LAST_FINGERPRINT, null),
        lastBackupTreeUri = prefs.getString(KEY_LAST_TREE_URI, null),
        lastBackupFileName = prefs.getString(KEY_LAST_FILE_NAME, null),
        lastBackupAtMillis = prefs.getLong(KEY_LAST_AT_MILLIS, 0L),
        lastCheckDate = prefs.getString(KEY_LAST_CHECK_DATE, null),
        lastStatus = prefs.getString(KEY_LAST_STATUS, "") ?: "",
        lastError = prefs.getString(KEY_LAST_ERROR, null),
    )

    private fun updateConfig(transform: (AutoBackupConfig) -> AutoBackupConfig): AutoBackupConfig {
        val next = transform(readConfig())
        prefs.edit()
            .putBoolean(KEY_ENABLED, next.enabled)
            .putString(KEY_TREE_URI, next.treeUri)
            .putString(KEY_FOLDER_LABEL, next.folderLabel)
            .putInt(KEY_HOUR, next.hour)
            .putInt(KEY_MINUTE, next.minute)
            .putString(KEY_LAST_FINGERPRINT, next.lastBackupFingerprint)
            .putString(KEY_LAST_TREE_URI, next.lastBackupTreeUri)
            .putString(KEY_LAST_FILE_NAME, next.lastBackupFileName)
            .putLong(KEY_LAST_AT_MILLIS, next.lastBackupAtMillis)
            .putString(KEY_LAST_CHECK_DATE, next.lastCheckDate)
            .putString(KEY_LAST_STATUS, next.lastStatus)
            .putString(KEY_LAST_ERROR, next.lastError)
            .apply()
        _state.value = next
        return next
    }

    companion object {
        private const val PREFS_NAME = "fitness_diary_auto_backup"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_TREE_URI = "tree_uri"
        private const val KEY_FOLDER_LABEL = "folder_label"
        private const val KEY_HOUR = "hour"
        private const val KEY_MINUTE = "minute"
        private const val KEY_LAST_FINGERPRINT = "last_fingerprint"
        private const val KEY_LAST_TREE_URI = "last_tree_uri"
        private const val KEY_LAST_FILE_NAME = "last_file_name"
        private const val KEY_LAST_AT_MILLIS = "last_at_millis"
        private const val KEY_LAST_CHECK_DATE = "last_check_date"
        private const val KEY_LAST_STATUS = "last_status"
        private const val KEY_LAST_ERROR = "last_error"

        const val AUTO_BACKUP_PREFIX = "健身日记-自动备份-"
        private const val ALARM_REQUEST_CODE = 18301
        private const val JOB_ID = 18302
        private val FILENAME_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss", Locale.US)
        private val SHORT_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.US)

        fun isAutoBackupFileName(name: String): Boolean =
            name.startsWith(AUTO_BACKUP_PREFIX) && name.lowercase(Locale.US).endsWith(".zip")

        fun autoBackupFileName(now: ZonedDateTime): String =
            "$AUTO_BACKUP_PREFIX${FILENAME_TIME.format(now)}.zip"

        fun formatShortTime(now: ZonedDateTime): String = SHORT_TIME.format(now)

        fun nextTriggerTime(hour: Int, minute: Int, now: ZonedDateTime): ZonedDateTime {
            val targetTime = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
            val todayTarget = now.toLocalDate().atTime(targetTime).atZone(now.zone)
            return if (todayTarget.isAfter(now)) todayTarget else now.toLocalDate().plusDays(1).atTime(targetTime).atZone(now.zone)
        }

        fun shouldRunCatchUp(config: AutoBackupConfig, now: ZonedDateTime): Boolean {
            if (!config.enabled || !config.hasFolder) return false
            val target = LocalTime.of(config.hour.coerceIn(0, 23), config.minute.coerceIn(0, 59))
            if (now.toLocalTime().isBefore(target)) return false
            return config.lastCheckDate != now.toLocalDate().toString()
        }

        fun formatTreeLabel(treeUri: Uri): String {
            val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
                ?: return treeUri.lastPathSegment ?: "已选择文件夹"
            val parts = docId.split(':', limit = 2)
            if (parts.size == 2) {
                val root = if (parts[0].equals("primary", ignoreCase = true)) "内部存储" else parts[0]
                val path = parts[1].trim('/').replace("/", " / ")
                return if (path.isBlank()) root else "$root / $path"
            }
            return docId.replace("/", " / ")
        }

        private fun hasPersistedAccess(context: Context, treeUri: Uri): Boolean =
            context.contentResolver.persistedUriPermissions.any {
                it.uri == treeUri && it.isReadPermission && it.isWritePermission
            }

        private fun alarmPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, AutoBackupAlarmReceiver::class.java)
            return PendingIntent.getBroadcast(
                context,
                ALARM_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        fun enqueueBackupJob(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            val info = JobInfo.Builder(JOB_ID, ComponentName(context, AutoBackupJobService::class.java))
                .setOverrideDeadline(0L)
                .build()
            scheduler.schedule(info)
        }
    }
}

class AutoBackupAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? FitnessDiaryApplication ?: return
        val now = ZonedDateTime.now()
        // 立刻排好下一次闹钟（推后 2 分钟，确保跨过当前触发窗口不会在同分钟重复触发）
        app.autoBackup.syncSchedule(now = now.plusMinutes(2))
        val config = app.autoBackup.currentConfig()
        if (config.enabled && config.hasFolder) {
            AutoBackupManager.enqueueBackupJob(context.applicationContext)
        }
    }
}

class AutoBackupBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_TIME_CHANGED &&
            action != Intent.ACTION_TIMEZONE_CHANGED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        val app = context.applicationContext as? FitnessDiaryApplication ?: return
        val now = ZonedDateTime.now()
        val config = app.autoBackup.currentConfig()
        app.autoBackup.syncSchedule(config, now)
        if (AutoBackupManager.shouldRunCatchUp(config, now)) {
            AutoBackupManager.enqueueBackupJob(context.applicationContext)
        }
    }
}

class AutoBackupJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as? FitnessDiaryApplication ?: return false
        job?.cancel()
        job = scope.launch {
            try {
                app.autoBackup.runBackup(AutoBackupTrigger.SCHEDULED)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return false
    }
}
