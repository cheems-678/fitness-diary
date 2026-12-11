package cn.wangguanwen.fitnessdiary

import android.app.Application
import androidx.annotation.MainThread
import androidx.room.Room
import cn.wangguanwen.fitnessdiary.data.AutoBackupManager
import cn.wangguanwen.fitnessdiary.data.BackupManager
import cn.wangguanwen.fitnessdiary.data.DiaryDatabase
import cn.wangguanwen.fitnessdiary.data.DiaryRepository

class FitnessDiaryApplication : Application() {
    private var hasOpenedDiary = false

    val repository: DiaryRepository by lazy {
        DiaryRepository(
            this,
            Room.databaseBuilder(this, DiaryDatabase::class.java, "fitness-diary.db")
                .addMigrations(DiaryDatabase.MIGRATION_1_2)
                .build(),
        )
    }
    val backups: BackupManager by lazy { BackupManager(repository) }
    val autoBackup: AutoBackupManager by lazy { AutoBackupManager(this, backups) }

    @MainThread
    internal fun shouldPlayIntro(restoringScreen: Boolean, animationsEnabled: Boolean): Boolean {
        val play = !hasOpenedDiary && !restoringScreen && animationsEnabled
        hasOpenedDiary = true
        return play
    }
}
