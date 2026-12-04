package ru.opencode.safe.data.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Разбор ответов сервисов с логотипами.
 *
 * Раньше логотипы не подтягивались: сервисы отдавали либо ICO-контейнер (Android его
 * не декодирует), либо картинку 32×32, либо вовсе заглушку «логотипа нет».
 */
class LogoBytesTest {

    /** Минимальный PNG: сигнатура плюс пустой блок данных — для проверки заголовка. */
    private fun pngBytes(): ByteArray = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52,
    )

    @Test
    fun `распознаётся PNG`() {
        assertTrue(LogoBytes.isPng(pngBytes()))
        assertFalse(LogoBytes.isPng(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun `распознаётся ICO`() {
        val ico = byteArrayOf(0, 0, 1, 0, 1, 0)
        assertTrue(LogoBytes.isIco(ico))
        assertFalse(LogoBytes.isPng(ico))
    }

    @Test
    fun `ICO с PNG внутри превращается в PNG`() {
        // Собираем настоящий ICO с одним кадром 32×32, внутри которого лежит PNG.
        val inner = pngBytes()
        val ico = buildIco(inner, width = 32, height = 32)

        assertTrue(LogoBytes.isIco(ico))
        val result = LogoBytes.toPng(ico)

        assertNotNull(result)
        assertTrue(LogoBytes.isPng(result!!))
    }

    @Test
    fun `из ICO берётся самый крупный кадр`() {
        val small = pngBytes()
        val large = pngBytes() + ByteArray(50)
        val ico = buildIcoTwoFrames(small, large)

        val result = LogoBytes.extractPngFromIco(ico)

        assertNotNull(result)
        // Крупный кадр длиннее — значит, выбран именно он.
        assertTrue(result!!.size > small.size)
    }

    @Test
    fun `пустой ICO не даёт картинки`() {
        val ico = byteArrayOf(0, 0, 1, 0, 0, 0)
        assertEquals(null, LogoBytes.extractPngFromIco(ico))
    }

    @Test
    fun `слишком маленький ответ считается заглушкой`() {
        // Сервисы отдают крошечную картинку, когда логотипа нет.
        assertTrue(LogoBytes.isPlaceholder(ByteArray(50)))
    }

    @Test
    fun `картинка нормального размера заглушкой не считается`() {
        val png = realPng(64, 64)
        assertFalse(LogoBytes.isPlaceholder(png))
    }

    @Test
    fun `JPEG распознаётся`() {
        assertTrue(LogoBytes.isJpeg(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
    }

    // ---------- вспомогательное ----------

    /**
     * Собирает ICO с одним кадром.
     *
     * Раскладка кадра (16 байт): размер по ширине и высоте, число цветов, резерв,
     * плоскости, биты на пиксель, размер данных (4 байта) и смещение данных (4 байта).
     */
    private fun buildIco(png: ByteArray, width: Int, height: Int): ByteArray {
        val header = ByteArrayOutputStream()
        header.write(byteArrayOf(0, 0, 1, 0))   // reserved, тип 1 (иконка)
        header.write(byteArrayOf(1, 0))         // число картинок
        header.write(byteArrayOf(width.toByte(), height.toByte()))
        header.write(byteArrayOf(0, 0))         // цветов в палитре, резерв
        header.write(byteArrayOf(1, 0))         // плоскости
        header.write(byteArrayOf(32, 0))        // бит на пиксель
        header.write(intLe(png.size))            // размер данных
        header.write(intLe(22))                  // смещение данных
        return header.toByteArray() + png
    }

    /** ICO с двумя кадрами: 16×16 и 32×32. */
    private fun buildIcoTwoFrames(small: ByteArray, large: ByteArray): ByteArray {
        val header = ByteArrayOutputStream()
        header.write(byteArrayOf(0, 0, 1, 0))
        header.write(byteArrayOf(2, 0))
        // первый кадр: 16×16
        header.write(byteArrayOf(16, 16))
        header.write(byteArrayOf(0, 0))
        header.write(byteArrayOf(1, 0))
        header.write(byteArrayOf(32, 0))
        header.write(intLe(small.size))
        header.write(intLe(22))
        // второй кадр: 32×32
        header.write(byteArrayOf(32, 32))
        header.write(byteArrayOf(0, 0))
        header.write(byteArrayOf(1, 0))
        header.write(byteArrayOf(32, 0))
        header.write(intLe(large.size))
        header.write(intLe(22 + small.size))
        return header.toByteArray() + small + large
    }

    private fun intLe(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 24) and 0xFF).toByte(),
    )

    /** Настоящий PNG нужного размера — собираем zip-контейнер вручную, без библиотек. */
    private fun realPng(width: Int, height: Int): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("IHDR"))
            zip.write(
                byteArrayOf(
                    0, 0, 0, 13,
                    'I'.code.toByte(), 'H'.code.toByte(), 'D'.code.toByte(), 'R'.code.toByte(),
                    (width shr 24).toByte(), (width shr 16).toByte(), (width shr 8).toByte(), width.toByte(),
                    (height shr 24).toByte(), (height shr 16).toByte(), (height shr 8).toByte(), height.toByte(),
                    8, 6, 0, 0, 0,
                ),
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("IDAT"))
            zip.write(ByteArray(64))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("IEND"))
            zip.closeEntry()
        }
        return out.toByteArray()
    }
}
