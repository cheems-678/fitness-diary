package cn.wangguanwen.fitnessdiary

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cn.wangguanwen.fitnessdiary.data.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutoBackupTest {
    private lateinit var context: Context
    private lateinit var database: DiaryDatabase
    private lateinit var repository: DiaryRepository
    private lateinit var backups: BackupManager
    private lateinit var autoBackup: AutoBackupManager
    private lateinit var backupDir: File

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("fitness_diary_auto_backup", Context.MODE_PRIVATE).edit().clear().commit()
        database = Room.inMemoryDatabaseBuilder(context, DiaryDatabase::class.java).allowMainThreadQueries().build()
        repository = DiaryRepository(context, database)
        backups = BackupManager(repository)
        autoBackup = AutoBackupManager(context, backups)
        backupDir = File(context.cacheDir, "auto-backup-test-${UUID.randomUUID()}").apply { mkdirs() }
    }

    @After
    fun teardown() {
        database.close()
        backupDir.deleteRecursively()
        repository.mediaDirectory.deleteRecursively()
    }

    @Test
    fun skipsWhenDatabaseIsEmptyAndKeepsExistingBackup() = runBlocking {
        val existing = File(backupDir, "${AutoBackupManager.AUTO_BACKUP_PREFIX}2026-12-09-220000.zip")
        existing.writeText("old-valid-backup")
        val now = ZonedDateTime.of(2026, 12, 10, 22, 0, 0, 0, ZoneId.of("Asia/Shanghai"))

        val outcome = autoBackup.runBackup(AutoBackupTrigger.SCHEDULED, now, FileBackupDirectory(backupDir))

        assertEquals(AutoBackupOutcome.SkippedEmpty, outcome)
        assertTrue(existing.isFile)
        assertEquals("old-valid-backup", existing.readText())
        assertEquals(listOf(existing.name), backupDir.list()?.toList())
    }

    @Test
    fun createsRestorableBackupSkipsUnchangedAndReplacesOnlyOldAutoBackupsOnChange() = runBlocking {
        val zone = ZoneId.of("Asia/Shanghai")
        val dir = FileBackupDirectory(backupDir)
        repository.save("2026-12-08", 6525, "深蹲 5 组", emptyList(), cardioDone = true)

        val day1 = ZonedDateTime.of(2026, 12, 8, 22, 0, 0, 0, zone)
        val first = autoBackup.runBackup(AutoBackupTrigger.SCHEDULED, day1, dir)
        assertTrue(first is AutoBackupOutcome.BackedUp)
        val firstName = (first as AutoBackupOutcome.BackedUp).fileName
        assertEquals(0, first.deletedOldCount)
        assertTrue(AutoBackupManager.isAutoBackupFileName(firstName))

        // 验证生成的自动备份包可被原有恢复流程完整校验
        val firstFile = File(backupDir, firstName)
        val pending = firstFile.inputStream().use { backups.prepareFrom(it) }
        assertEquals(1, pending.records.size)
        assertEquals(listOf("2026-12-08"), pending.cardioDates)
        pending.discard()

        // 没有任何新改动时，直接跳过，不删旧包、不建新包
        val day2 = ZonedDateTime.of(2026, 12, 9, 22, 0, 0, 0, zone)
        val unchanged = autoBackup.runBackup(AutoBackupTrigger.SCHEDULED, day2, dir)
        assertEquals(AutoBackupOutcome.SkippedUnchanged(firstName), unchanged)
        assertEquals(listOf(firstName), backupDir.list()?.sorted())

        // 同目录放一个用户自己的手动备份或其他文件，绝不能被误删
        val manualFile = File(backupDir, "健身日记备份-手动.zip").apply { writeText("keep-me") }
        repository.save("2026-12-09", 6510, "新增一天记录", emptyList(), cardioDone = false)

        val day2Later = ZonedDateTime.of(2026, 12, 9, 22, 5, 0, 0, zone)
        val replaced = autoBackup.runBackup(AutoBackupTrigger.SCHEDULED, day2Later, dir)
        assertTrue(replaced is AutoBackupOutcome.BackedUp)
        val secondName = (replaced as AutoBackupOutcome.BackedUp).fileName
        assertEquals(1, replaced.deletedOldCount)
        assertFalse(firstFile.exists())
        assertTrue(File(backupDir, secondName).isFile)
        assertTrue(manualFile.isFile)
        assertEquals("keep-me", manualFile.readText())
    }

    @Test
    fun preservesOldBackupWhenWriteFailsHalfway() = runBlocking {
        val zone = ZoneId.of("Asia/Shanghai")
        val realDir = FileBackupDirectory(backupDir)
        repository.save("2026-12-08", 6500, "第一天", emptyList(), cardioDone = false)

        val first = autoBackup.runBackup(
            AutoBackupTrigger.SCHEDULED,
            ZonedDateTime.of(2026, 12, 8, 22, 0, 0, 0, zone),
            realDir,
        ) as AutoBackupOutcome.BackedUp
        val firstFile = File(backupDir, first.fileName)
        val originalBytes = firstFile.readBytes()

        repository.save("2026-12-09", 6490, "第二天", emptyList(), cardioDone = true)
        val failingDir = object : BackupDirectory by realDir {
            override fun openOutputStream(entry: BackupEntry): OutputStream = object : OutputStream() {
                override fun write(b: Int) = throw IOException("模拟空间不足")
                override fun write(b: ByteArray, off: Int, len: Int) = throw IOException("模拟空间不足")
            }
        }

        val failed = autoBackup.runBackup(
            AutoBackupTrigger.SCHEDULED,
            ZonedDateTime.of(2026, 12, 9, 22, 0, 0, 0, zone),
            failingDir,
        )
        assertTrue(failed is AutoBackupOutcome.Failed)
        assertTrue(firstFile.isFile)
        assertTrue(firstFile.readBytes().contentEquals(originalBytes))
        assertEquals(listOf(first.fileName), backupDir.list()?.toList())
    }

    @Test
    fun recreatesBackupWhenExistingFileWasManuallyRemoved() = runBlocking {
        val zone = ZoneId.of("Asia/Shanghai")
        val dir = FileBackupDirectory(backupDir)
        repository.save("2026-12-10", 6500, "记录", emptyList(), cardioDone = false)

        val first = autoBackup.runBackup(
            AutoBackupTrigger.SCHEDULED,
            ZonedDateTime.of(2026, 12, 10, 22, 0, 0, 0, zone),
            dir,
        ) as AutoBackupOutcome.BackedUp
        assertTrue(File(backupDir, first.fileName).delete())

        val recreated = autoBackup.runBackup(
            AutoBackupTrigger.SCHEDULED,
            ZonedDateTime.of(2026, 12, 11, 22, 0, 0, 0, zone),
            dir,
        )
        assertTrue(recreated is AutoBackupOutcome.BackedUp)
        assertEquals(1, backupDir.list()?.size)
    }

    @Test
    fun calculatesNextTriggerAndCatchUpAccurately() {
        val zone = ZoneId.of("Asia/Shanghai")
        val before = ZonedDateTime.of(2026, 12, 10, 21, 59, 0, 0, zone)
        assertEquals(
            ZonedDateTime.of(2026, 12, 10, 22, 0, 0, 0, zone),
            AutoBackupManager.nextTriggerTime(22, 0, before),
        )
        val exact = ZonedDateTime.of(2026, 12, 10, 22, 0, 0, 0, zone)
        assertEquals(
            ZonedDateTime.of(2026, 12, 11, 22, 0, 0, 0, zone),
            AutoBackupManager.nextTriggerTime(22, 0, exact),
        )

        val enabled = AutoBackupConfig(enabled = true, treeUri = "content://test/tree", hour = 22, minute = 0)
        assertFalse(AutoBackupManager.shouldRunCatchUp(enabled, before))
        assertTrue(AutoBackupManager.shouldRunCatchUp(enabled, exact))
        assertFalse(AutoBackupManager.shouldRunCatchUp(enabled.copy(lastCheckDate = "2026-12-10"), exact))
        assertFalse(AutoBackupManager.shouldRunCatchUp(enabled.copy(enabled = false), exact))
        assertFalse(AutoBackupManager.shouldRunCatchUp(enabled.copy(treeUri = null), exact))
    }
}
