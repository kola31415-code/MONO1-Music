package com.mono.music

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Process
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

class CrashReportApplication : Application() {
    private var reportDialogShown = false

    override fun onCreate() {
        super.onCreate()
        installCrashHandler()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (activity !is MainActivity || reportDialogShown) return
                val report = readCrashReport() ?: return
                reportDialogShown = true
                AlertDialog.Builder(activity)
                    .setTitle("MONO Music: отчёт о сбое")
                    .setMessage(
                        "При предыдущем запуске приложение завершилось с ошибкой. " +
                        "Отчёт хранится только на этом устройстве. " +
                        "Нажми «Скопировать», чтобы передать его для диагностики.\n\n" +
                        report.take(1400)
                    )
                    .setPositiveButton("Скопировать отчёт") { _, _ ->
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("MONO Music crash report", report))
                        crashFile().delete()
                    }
                    .setNegativeButton("Позже", null)
                    .setNeutralButton("Удалить отчёт") { _, _ -> crashFile().delete() }
                    .show()
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: android.os.Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: android.os.Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private fun crashFile() = File(filesDir, "mono_last_crash.txt")

    private fun readCrashReport(): String? = try {
        crashFile().takeIf { it.isFile && it.length() in 1..40000L }?.readText()
    } catch (_: Exception) {
        null
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val writer = StringWriter()
                error.printStackTrace(PrintWriter(writer))
                val report = buildString {
                    appendLine("MONO Music crash report")
                    appendLine("Thread: ${thread.name}")
                    appendLine("Exception: ${error.javaClass.name}")
                    appendLine()
                    append(writer.toString())
                }.take(40000)
                crashFile().writeText(report)
            } catch (_: Exception) {
                // Never let report-writing failure hide the original crash.
            }

            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                Process.killProcess(Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }
}
