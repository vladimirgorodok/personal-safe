package ru.opencode.safe.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Имена файлов резервной копии.
 *
 * Копия раньше называлась `personal-safe-backup.bin`. Потом в имя добавили аккаунт,
 * и старые копии перестали находиться: на планшете приложение показывало «копий нет»,
 * хотя копия лежала в Drive.
 */
class BackupFileNameTest {

    private fun names(account: String?): List<String> = listOf(
        DriveBackupClient.NAME_BACKUP,
        DriveBackupClient.NAME_BACKUP_PREV,
        DriveBackupClient.NAME_KEY,
    )

    @Test
    fun `прежнее имя копии остаётся известным`() {
        // По этому имени лежат копии, сделанные версиями до 2.16.
        assertEquals("personal-safe-backup.bin", DriveBackupClient.NAME_BACKUP)
    }

    @Test
    fun `прежнее имя ключа остаётся известным`() {
        assertEquals("personal-safe-backup.key", DriveBackupClient.NAME_KEY)
    }

    @Test
    fun `имя с аккаунтом отличается от прежнего`() {
        val client = DriveBackupClient()
        val withAccount = client.backupName("user@example.com")
        assertTrue(withAccount != DriveBackupClient.NAME_BACKUP)
        assertTrue(withAccount.contains("user_example.com"))
    }

    @Test
    fun `локальный режим использует прежнее имя`() {
        val client = DriveBackupClient()
        assertEquals(DriveBackupClient.NAME_BACKUP, client.backupName(null))
        assertEquals(DriveBackupClient.NAME_KEY, client.keyName(null))
    }

    @Test
    fun `два аккаунта дают разные имена`() {
        val client = DriveBackupClient()
        assertTrue(client.backupName("a@example.com") != client.backupName("b@example.com"))
    }

    @Test
    fun `имя пригодно для файла`() {
        val client = DriveBackupClient()
        val name = client.backupName("Иван+тест@example.com")
        assertTrue(name.all { it.isLetterOrDigit() || it == '_' || it == '.' || it == '-' })
    }
}
