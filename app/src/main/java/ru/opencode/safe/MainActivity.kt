package ru.opencode.safe

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import ru.opencode.safe.ui.AppRoot

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // Секреты не должны попадать на снимок экрана или в список недавних приложений.
        ScreenGuard.secure(this)
        setContent { AppRoot() }
    }
}
