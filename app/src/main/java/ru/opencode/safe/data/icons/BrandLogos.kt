package ru.opencode.safe.data.icons

/**
 * Локальный набор логотипов брендов.
 *
 * Знаки взяты из simple-icons (векторные, монохромные) и лежат в res/drawable.
 * Основной источник логотипа: он всегда под рукой, не требует интернета и всегда чёткий.
 * Сеть — только запасной путь для брендов, которых здесь нет.
 */
object BrandLogos {

    /** Логотип бренда: название, домены и ресурс векторного знака. */
    class Logo(val name: String, val domains: List<String>, val resId: Int)

    private val all: List<Logo> = listOf(
        Logo("GitHub", listOf("github.com"), ru.opencode.safe.R.drawable.brand_github),
        Logo("GitLab", listOf("gitlab.com"), ru.opencode.safe.R.drawable.brand_gitlab),
        Logo("Google", listOf("google.com", "google.ru", "googleapis.com", "googleusercontent.com"), ru.opencode.safe.R.drawable.brand_google),
        Logo("OpenAI", listOf("openai.com"), ru.opencode.safe.R.drawable.brand_openai),
        Logo("Anthropic", listOf("anthropic.com"), ru.opencode.safe.R.drawable.brand_anthropic),
        Logo("Telegram", listOf("telegram.org", "t.me"), ru.opencode.safe.R.drawable.brand_telegram),
        Logo("VK", listOf("vk.com"), ru.opencode.safe.R.drawable.brand_vk),
        Logo("Amazon", listOf("amazon.com"), ru.opencode.safe.R.drawable.brand_amazon),
        Logo("AWS", listOf("aws.amazon.com"), ru.opencode.safe.R.drawable.brand_aws),
        Logo("Slack", listOf("slack.com"), ru.opencode.safe.R.drawable.brand_slack),
        Logo("Discord", listOf("discord.com", "discord.gg"), ru.opencode.safe.R.drawable.brand_discord),
        Logo("Notion", listOf("notion.so"), ru.opencode.safe.R.drawable.brand_notion),
        Logo("Figma", listOf("figma.com"), ru.opencode.safe.R.drawable.brand_figma),
        Logo("Docker", listOf("docker.com", "hub.docker.com"), ru.opencode.safe.R.drawable.brand_docker),
        Logo("Meta", listOf("meta.com"), ru.opencode.safe.R.drawable.brand_meta),
        Logo("Facebook", listOf("facebook.com"), ru.opencode.safe.R.drawable.brand_facebook),
        Logo("Stripe", listOf("stripe.com"), ru.opencode.safe.R.drawable.brand_stripe),
        Logo("PayPal", listOf("paypal.com"), ru.opencode.safe.R.drawable.brand_paypal),
        Logo("Spotify", listOf("spotify.com"), ru.opencode.safe.R.drawable.brand_spotify),
        Logo("Cloudflare", listOf("cloudflare.com"), ru.opencode.safe.R.drawable.brand_cloudflare),
        Logo("DigitalOcean", listOf("digitalocean.com"), ru.opencode.safe.R.drawable.brand_digitalocean),
        Logo("Shopify", listOf("shopify.com"), ru.opencode.safe.R.drawable.brand_shopify),
        Logo("Google Cloud", listOf("cloud.google.com"), ru.opencode.safe.R.drawable.brand_cloud),
        Logo("Dribbble", listOf("dribbble.com"), ru.opencode.safe.R.drawable.brand_dribbble),
        Logo("Microsoft", listOf("microsoft.com", "azure.microsoft.com"), ru.opencode.safe.R.drawable.brand_microsoft),
    )

    private val byDomain: Map<String, Logo> = buildMap {
        all.forEach { logo -> logo.domains.forEach { put(it, logo) } }
    }

    /** Все логотипы. */
    val logos: List<Logo> get() = all

    /**
     * Логотип по домену.
     *
     * Поддомены тоже находятся: api.github.com → github.com.
     */
    fun forDomain(domain: String?): Logo? {
        if (domain.isNullOrBlank()) return null
        val clean = domain.substringAfter("://").substringBefore('/').lowercase()
        byDomain[clean]?.let { return it }
        val root = clean.substringAfterLast('.')
        val head = clean.substringBefore('.')
        return byDomain["$root.$head"]
    }
}
