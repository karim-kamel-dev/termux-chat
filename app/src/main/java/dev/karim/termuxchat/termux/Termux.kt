package dev.karim.termuxchat.termux

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dev.karim.termuxchat.core.Session
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.util.UUID

data class TermuxResult(
    val executionId: String,
    val stdout: String,
    val stderr: String,
    val exitCode: Int?,
    val error: String?,
)

sealed interface Dispatch {
    data class Sent(val executionId: String) : Dispatch
    data class Failed(val reason: Reason, val detail: String) : Dispatch
}

enum class Reason { TERMUX_MISSING, PERMISSION, REFUSED }

object TermuxResults {
    private val _flow = MutableSharedFlow<TermuxResult>(extraBufferCapacity = 64)
    val flow: SharedFlow<TermuxResult> = _flow
    fun publish(r: TermuxResult) {
        _flow.tryEmit(r)
    }
}

object TermuxRunner {
    const val PACKAGE = "com.termux"
    const val SERVICE = "com.termux.app.RunCommandService"
    const val ACTION = "com.termux.RUN_COMMAND"
    const val PERMISSION = "com.termux.permission.RUN_COMMAND"
    const val BASH = "/data/data/com.termux/files/usr/bin/bash"
    const val HOME = "/data/data/com.termux/files/home"

    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (_: Exception) {
        false
    }

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Build the RUN_COMMAND intent. Pure apart from reading the id; exposed for tests. */
    fun buildIntent(command: String, terminal: Boolean, resultIntent: PendingIntent?, cwd: String = HOME): Intent =
        Intent(ACTION).apply {
            setClassName(PACKAGE, SERVICE)
            putExtra("com.termux.RUN_COMMAND_PATH", BASH)
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", if (terminal) command else Session.wrap(command)))
            putExtra("com.termux.RUN_COMMAND_WORKDIR", cwd)
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", !terminal)
            if (terminal) putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            if (resultIntent != null) putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", resultIntent)
        }

    fun run(context: Context, command: String, terminal: Boolean, cwd: String = HOME): Dispatch {
        if (!isInstalled(context)) return Dispatch.Failed(Reason.TERMUX_MISSING, "Termux is not installed.")
        if (!hasPermission(context)) return Dispatch.Failed(Reason.PERMISSION, "Permission to run commands in Termux is not granted.")
        val id = UUID.randomUUID().toString()
        val result = Intent(context, ResultReceiver::class.java).apply {
            action = ResultReceiver.ACTION
            putExtra(ResultReceiver.EXTRA_ID, id)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val pending = PendingIntent.getBroadcast(context, id.hashCode(), result, flags)
        return try {
            context.startService(buildIntent(command, terminal, if (terminal) null else pending, cwd))
            Dispatch.Sent(id)
        } catch (e: Throwable) {
            Dispatch.Failed(Reason.REFUSED, e.javaClass.simpleName + ": " + (e.localizedMessage ?: ""))
        }
    }
}

/** Receives the result Termux sends back for background commands. */
class ResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val b = intent.getBundleExtra("result")
        val errmsg = b?.getString("errmsg")?.takeIf { it.isNotBlank() }
        TermuxResults.publish(
            TermuxResult(
                executionId = id,
                stdout = b?.getString("stdout").orEmpty(),
                stderr = b?.getString("stderr").orEmpty(),
                exitCode = if (b != null && b.containsKey("exitCode")) b.getInt("exitCode") else null,
                error = errmsg,
            )
        )
    }

    companion object {
        const val ACTION = "dev.karim.termuxchat.RESULT"
        const val EXTRA_ID = "execution_id"
    }
}
