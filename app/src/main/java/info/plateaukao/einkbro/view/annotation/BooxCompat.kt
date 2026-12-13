package info.plateaukao.einkbro.view.annotation

import android.os.Build
import org.lsposed.hiddenapibypass.HiddenApiBypass

object BooxCompat {

    val isBooxDevice: Boolean by lazy {
        val isOnyxBrand = Build.MANUFACTURER.equals("ONYX", ignoreCase = true) ||
            Build.BRAND.equals("ONYX", ignoreCase = true)
        if (!isOnyxBrand) {
            false
        } else {
            try {
                Class.forName("com.onyx.android.sdk.pen.TouchHelper")
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    val maxTouchPressure: Float by lazy {
        if (!isBooxDevice) {
            1f
        } else {
            queryMaxTouchPressure() ?: DEFAULT_BOOX_MAX_PRESSURE
        }
    }

    fun normalizeRawPressure(
        rawPressure: Float,
        maxPressure: Float = maxTouchPressure,
    ): Float {
        if (!rawPressure.isFinite() || rawPressure <= 0f) return 0f
        val normalized = if (maxPressure > 1f) rawPressure / maxPressure else rawPressure
        return normalized.coerceIn(0f, 1f)
    }

    private fun queryMaxTouchPressure(): Float? {
        val candidates = listOf(
            "com.onyx.android.sdk.api.device.epd.EpdController",
            "com.onyx.android.sdk.device.EpdController",
        )
        for (className in candidates) {
            try {
                val clazz = Class.forName(className)
                val method = clazz.getMethod("getMaxTouchPressure")
                val value = (method.invoke(null) as? Number)?.toFloat()
                if (value != null && value.isFinite() && value > 0f) {
                    return value
                }
            } catch (_: Throwable) {
                // Try next candidate or fall back to default.
            }
        }
        return null
    }

    fun initHiddenApiBypass() {
        if (isBooxDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                HiddenApiBypass.addHiddenApiExemptions("")
            } catch (_: Throwable) {
                // Best-effort exemption for Onyx SDK hidden API reflection.
            }
        }
    }

    private const val DEFAULT_BOOX_MAX_PRESSURE = 4096f
}
