package ru.opencode.safe.data.crypto

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Атомарная запись файла.
 *
 * Старый способ («записать во временный файл → удалить основной → переименовать») оставлял
 * окно, в котором файла не было вообще: краш или выключение питания в этот момент означали
 * потерю всего сейфа. Здесь файл заменяется переименованием — либо новая версия целиком,
 * либо старая целиком, промежуточных состояний нет.
 *
 * Временный файл у каждой записи свой, поэтому две параллельные записи не мешают друг другу.
 */
object AtomicFile {

    fun write(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
        try {
            tmp.writeBytes(bytes)
            // Сбрасываем содержимое на диск: иначе после сбоя питания файл может оказаться пустым.
            runCatching { FileOutputStream(tmp, true).use { it.fd.sync() } }
            move(tmp, target)
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    private fun move(tmp: File, target: File) {
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            // Файловая система может не уметь атомарное перемещение — обычная замена тоже
            // безопасна: целевой файл либо старый, либо новый.
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
