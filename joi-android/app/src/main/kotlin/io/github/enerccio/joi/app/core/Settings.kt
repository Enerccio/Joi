package io.github.enerccio.joi.app.core

/** What the app keeps between its runs (SharedPreferences on the phone, a map in tests). */
interface Settings {
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
    fun getBoolean(key: String): Boolean = getString(key) == "true"
    fun putBoolean(key: String, value: Boolean) = putString(key, value.toString())
}

class MemorySettings(private val values: MutableMap<String, String> = mutableMapOf()) : Settings {
    override fun getString(key: String) = values[key]
    override fun putString(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}
