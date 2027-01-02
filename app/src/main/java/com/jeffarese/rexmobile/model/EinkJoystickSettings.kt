package com.jeffarese.rexmobile.model

import android.content.SharedPreferences

internal data class JoystickSettings(
    val enabled: Boolean = true,
    val delayMs: Int = 400,
    val verticalMs: Int = 180,
    val horizontalMs: Int = 120,
)

internal fun joystickSetting(prefs: SharedPreferences): Setting<JoystickSettings> {
    val defaults = JoystickSettings()
    val saved = JoystickSettings(
        prefs.getBoolean("stick_enabled", defaults.enabled),
        prefs.getInt("stick_delay", defaults.delayMs).coerceIn(250, 600),
        prefs.getInt("stick_vertical", defaults.verticalMs).coerceIn(80, 250),
        prefs.getInt("stick_horizontal", defaults.horizontalMs).coerceIn(80, 250),
    )
    return Setting(saved) {
        prefs.edit().putBoolean("stick_enabled", it.enabled).putInt("stick_delay", it.delayMs)
            .putInt("stick_vertical", it.verticalMs).putInt("stick_horizontal", it.horizontalMs).apply()
    }
}
