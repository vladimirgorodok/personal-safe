package ru.opencode.safe.data.icons

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import ru.opencode.safe.data.ai.BrandCatalog
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class IconResult(
    val file: File?,
    val remoteUrl: String?,
    val brandDomain: String?,
    val brandName: String?,
)

/**
 * Иконки категорий и брендов.
 *
 * Локальный набор логотипов (см. [BrandLogo]) — основной источник: он работает всегда,
 * не требует интернета и не зависит от чужих сервисов. Сеть — запасной путь, когда бренда
 * нет в наборе.
 *
 * Запасной путь проверяет несколько адресов подряд, потому что каждый из них закрыт
 * для части доменов: clearbit перестал отдавать картинки, google отдаёт только 32×32,
 * а duckduckgo отвечает по адресу с расширением .ico, причём внутри лежит PNG.
 */
class IconRepository(
    private val dir: File,
    private val http: OkHttpClient = defaultClient(),
    private val context: android.content.Context? = null,
) {

    init {
        if (!dir.exists()) dir.mkdirs()
    }

    val directory: File get() = dir

    fun fileFor(name: String?): File? {
        if (name.isNullOrBlank()) return null
        val f = File(dir, name)
        return if (f.exists()) f else null
    }

    /** Ищет логотип известного бренда по названию или домену. */
    suspend fun resolveForQuery(query: String): IconResult = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext IconResult(null, null, null, null)

        val brand = BrandCatalog.detect(q) ?: BrandCatalog.search(q).firstOrNull()
        if (brand != null) return@withContext resolveForBrand(brand.domain).copy(brandName = brand.name)

        val domain = when {
            q.contains('.') -> q.substringAfter("://").substringBefore('/').lowercase()
            else -> listOf("$q.com", "$q.ru", "$q.io").firstOrNull { tld -> downloadLogo(tld) != null } ?: "$q.com"
        }
        val file = downloadLogo(domain)
        IconResult(file, logoUrl(domain), domain, q)
    }

    suspend fun resolveForBrand(domain: String): IconResult = withContext(Dispatchers.IO) {
        if (domain.isBlank()) return@withContext IconResult(null, null, null, null)
        val clean = domain.substringAfter("://").substringBefore('/').lowercase()

        // Локальный набор логотипов: надёжнее и чётче любого найденного в интернете.
        BrandLogos.forDomain(clean)?.let { logo ->
            val file = saveLocal(clean, logo.resId)
            if (file != null) {
                return@withContext IconResult(file, null, clean, logo.name)
            }
        }

        val file = downloadLogo(clean)
        val brand = BrandCatalog.byDomain(clean)
        IconResult(file, logoUrl(clean), clean, brand?.name ?: clean.substringBefore('.'))
    }

    private fun downloadLogo(domain: String): File? {
        if (domain.isBlank()) return null
        val target = File(dir, "logo_" + sanitize(domain) + ".png")

        for (candidate in candidateUrls(domain)) {
            val bytes = fetch(candidate) ?: continue
            if (bytes.size < 200) continue
            // Ответ «логотипа нет» — картинка-заглушка. Её лучше не сохранять.
            if (LogoBytes.isPlaceholder(bytes)) continue
            val png = LogoBytes.toPng(bytes) ?: continue
            if (png.size < 200) continue
            return runCatching {
                target.writeBytes(png)
                target
            }.getOrNull()
        }
        return null
    }

    /**
     * Адреса, где ищем логотип по порядку.
     *
     * Первый — сама страница бренда: там лежит apple-touch-icon в приличном качестве.
     * Вторые — сервисы favicon: google отдаёт картинку 32×32, duckduckgo — ICO-контейнер,
     * внутри которого PNG (его нужно распаковать).
     */
    private fun candidateUrls(domain: String): List<String> = listOf(
        "https://$domain/apple-touch-icon.png",
        "https://www.google.com/s2/favicons?domain=$domain&sz=128",
        "https://icons.duckduckgo.com/ip3/$domain.ico",
    )

    private fun fetch(url: String): ByteArray? = runCatching {
        val request = Request.Builder().url(url).header("User-Agent", "SafeApp/1.0").get().build()
        http.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val bytes = resp.body?.bytes() ?: return@use null
            bytes
        }
    }.getOrNull()

    /** Сохраняет локальный логотип в файл кэша и отдаёт путь. */
    private fun saveLocal(domain: String, resId: Int): File? = runCatching {
        val target = File(dir, "logo_" + sanitize(domain) + ".png")
        if (target.exists()) return@runCatching target
        val bitmap = drawableToBitmap(resId)
        target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        target
    }.getOrNull()

    /** Раскрашивает векторный знак в белый и превращает в картинку. */
    private fun drawableToBitmap(resId: Int, size: Int = 256): Bitmap {
        val ctx = context ?: return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val drawable = androidx.core.content.ContextCompat.getDrawable(ctx, resId)
            ?: return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        drawable.setTint(android.graphics.Color.WHITE)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bitmap
    }

    /** Рисует иконку-заглушку: градиент по seed + инициалы. */
    fun ensureGenerated(name: String, seed: Long): File {
        val target = File(dir, "gen_" + sanitize(name) + ".png")
        if (target.exists()) return target
        val bitmap = drawGenerated(name, seed)
        target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return target
    }

    private fun drawGenerated(name: String, seed: Long): Bitmap {
        val size = 256
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val rnd = abs(seed) or 1L

        val hue = (rnd % 360).toFloat()
        val start = Color.HSVToColor(floatArrayOf(hue, 0.62f, 0.95f))
        val end = Color.HSVToColor(floatArrayOf((hue + 42f) % 360f, 0.78f, 0.62f))

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), start, end, Shader.TileMode.CLAMP)
        val radius = size * 0.28f
        canvas.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), radius, radius, paint)

        // стеклянный блик
        val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
        gloss.shader = LinearGradient(0f, 0f, 0f, size * 0.5f, Color.argb(90, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), radius, radius, gloss)

        val initials = initialsOf(name)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size * if (initials.length > 1) 0.40f else 0.48f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            setShadowLayer(6f, 0f, 3f, Color.argb(80, 0, 0, 0))
        }
        val y = size / 2f - (text.descent() + text.ascent()) / 2f
        canvas.drawText(initials, size / 2f, y, text)

        return bitmap
    }

    private fun initialsOf(name: String): String {
        val cleaned = name.trim().removePrefix("Категория ").ifBlank { "?" }
        val words = cleaned.split(Regex("[\\s-]+")).filter { it.isNotBlank() }
        return when {
            words.isEmpty() -> "?"
            words.size == 1 -> words[0].take(2).uppercase()
            else -> (words[0].take(1) + words[1].take(1)).uppercase()
        }
    }

    /**
     * Имя файла для иконки.
     *
     * Раньше кириллица полностью отбрасывалась, и «Токены», «Пароли» и «Другое» давали
     * один и тот же файл — в карточке показывались чужие инициалы. Теперь к имени
     * добавляется короткий хэш исходного текста.
     */
    fun sanitize(value: String): String {
        val latin = value.lowercase().replace(Regex("[^a-z0-9._-]"), "_").take(32).trim('_')
        val hash = Integer.toHexString(value.hashCode()).take(8)
        val base = latin.ifBlank { "icon" }
        return "${base}_$hash"
    }

    companion object {
        fun logoUrl(domain: String): String = "https://www.google.com/s2/favicons?domain=$domain&sz=128"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
