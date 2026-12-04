package ru.opencode.safe.data.settings

enum class DarkMode { SYSTEM, LIGHT, DARK }

data class DisplaySettings(
    val themeSetId: String = "aurora",
    val darkMode: DarkMode = DarkMode.DARK,
    val dynamicColor: Boolean = false,
    val glassEffects: Boolean = true,
    /** 1f — как задумано темой, 0f — полностью прозрачные карточки. */
    val cardOpacity: Float = 1f,
    /** Насыщенность фонового градиента: 1f — полная, 0f — только базовый цвет. */
    val backgroundOpacity: Float = 1f,
    /** Прозрачность рамок и разделителей. */
    val borderOpacity: Float = 1f,
    val splashEnabled: Boolean = true,
    val aiSuggestCategory: Boolean = true,
    val googleClientId: String = "",
    val biometricLock: Boolean = false,
    /** Не спрашивать Google-аккаунт при каждом запуске — входить в сохранённый профиль. */
    val rememberSignIn: Boolean = true,
    /** Сама сохранять копию в Google Drive после каждого изменения. */
    val autoBackup: Boolean = true,
    /**
     * Ключ шифрования копии лежит только на этом устройстве.
     *
     * В обычном режиме ключ хранится рядом с копией в Drive, поэтому перенос на
     * новое устройство не требует фразы. Но тогда копию защищает только пароль
     * Google-аккаунта. Если включить этот флаг, копия шифруется ключом устройства
     * и для переноса понадобится фраза.
     */
    val keyOnDeviceOnly: Boolean = false,
    val onboarded: Boolean = false,
)
