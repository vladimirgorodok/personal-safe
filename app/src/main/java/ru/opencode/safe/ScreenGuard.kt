package ru.opencode.safe

import android.app.Activity
import android.view.WindowManager

/**
 * Защита экрана от попадания в чужие руки.
 *
 * В приложении хранятся пароли и токены, поэтому снимок экрана и список недавних
 * приложений не должны показывать содержимое сейфа. FLAG_SECURE запрещает и то и другое.
 */
object ScreenGuard {

    /** Включает защиту окна. Вызывается на каждом экране приложения. */
    fun secure(activity: Activity?) {
        val window = activity?.window ?: return
        runCatching {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}
