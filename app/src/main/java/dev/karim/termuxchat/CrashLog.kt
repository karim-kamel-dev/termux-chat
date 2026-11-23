package dev.karim.termuxchat

import android.content.Context

/** Saves the last uncaught exception so the next launch can show it. Stays on the device. */
object CrashLog {
    private const val FILE = "crash"
    private const val KEY = "last"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                var root: Throwable = error
                while (root.cause != null && root.cause !== root) root = root.cause!!
                val text = ("ROOT CAUSE: " + root.toString() + "\n" + (root.stackTrace.firstOrNull()?.toString() ?: "") + "\n---\n" +
                    Thread.currentThread().name + "\n" + android.util.Log.getStackTraceString(error)).take(4000)
                app.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, text).commit()
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun read(context: Context): String? =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null)

    fun clear(context: Context) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
