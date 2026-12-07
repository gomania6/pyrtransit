package pl.poznan.pyrtransit.data.notifications

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * Проверка системной оптимизации батареи (HyperOS / MIUI / OneUI / Doze)
 * при первом запуске режима сопровождения поездки «Еду».
 */
object BatteryOptimizationHelper {

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun firmwareHintName(): String {
        val brand = Build.MANUFACTURER.orEmpty().lowercase()
        return when {
            "xiaomi" in brand || "redmi" in brand || "poco" in brand -> "HyperOS / MIUI"
            "samsung" in brand -> "OneUI"
            "huawei" in brand || "honor" in brand -> "EMUI / MagicOS"
            "oppo" in brand || "realme" in brand || "oneplus" in brand -> "ColorOS / OxygenOS"
            else -> "Android"
        }
    }

    /**
     * Открывает системные настройки исключения приложения из оптимизации батареи.
     */
    fun openBatteryOptimizationSettings(context: Context) {
        val directIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val appDetailsIntent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(directIntent) }
            .onFailure { runCatching { context.startActivity(appDetailsIntent) } }
    }
}
