package io.github.enerccio.joi.app.android

import android.content.Context
import io.github.enerccio.joi.app.core.Settings

/** The app's settings in SharedPreferences. */
class AndroidSettings(context: Context) : Settings {
    private val prefs = context.getSharedPreferences("joi", Context.MODE_PRIVATE)

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}
