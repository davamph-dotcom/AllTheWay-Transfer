package com.davide.allthewaytransfer

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.DateFormat
import java.util.Date

/** Registra gli arresti anomali e li segnala alla riapertura successiva. */
object CrashLog {
    private fun file(ctx: Context) = File(ctx.filesDir, "last_crash.log")

    fun install(ctx: Context) {
        val appCtx = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter(); throwable.printStackTrace(PrintWriter(sw))
                file(appCtx).writeText(
                    "Data: ${DateFormat.getDateTimeInstance().format(Date())}\n" +
                    "Thread: ${thread.name}\n" +
                    "Versione app: " + runCatching { appCtx.packageManager.getPackageInfo(appCtx.packageName, 0).versionName }.getOrDefault("?") + "\n" +
                    "Dispositivo: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}\n\n" +
                    sw.toString()
                )
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun pending(ctx: Context): String? = runCatching {
        file(ctx).takeIf { it.exists() && it.length() > 0 }?.readText()
    }.getOrNull()

    fun clear(ctx: Context) { runCatching { file(ctx).delete() } }
}
