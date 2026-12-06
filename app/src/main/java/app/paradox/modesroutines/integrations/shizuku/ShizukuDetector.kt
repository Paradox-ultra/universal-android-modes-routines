package app.paradox.modesroutines.integrations.shizuku

import android.content.Context
import android.content.pm.PackageManager

data class ShizukuStatus(val installed: Boolean, val versionName: String?, val summary: String)

/**
 * Detection only. Binding to the Shizuku service and running privileged operations is NOT implemented
 * in this build (no Shizuku API dependency is included). Nothing privileged is ever executed silently.
 */
object ShizukuDetector {
    const val PACKAGE = "moe.shizuku.privileged.api"

    fun status(ctx: Context): ShizukuStatus = try {
        val info = ctx.packageManager.getPackageInfo(PACKAGE, 0)
        ShizukuStatus(true, info.versionName,
            "Shizuku ${info.versionName} is installed. Privileged operations through Shizuku are not implemented in this build.")
    } catch (e: PackageManager.NameNotFoundException) {
        ShizukuStatus(false, null, "Shizuku is not installed. Every feature in this build works without it.")
    }
}
