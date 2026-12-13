package info.plateaukao.einkbro.view.annotation

import android.graphics.Rect
import android.os.Build
import android.view.View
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

    /**
     * Triggers an E-ink partial refresh limited to [localRect] (in [targetView] local px)
     * so adjusted WebView ink replaces raw hardware ink immediately without flashing the full screen.
     * Returns true if an Onyx region-refresh API was invoked successfully.
     */
    fun refreshScreenRegion(targetView: View, localRect: Rect): Boolean {
        if (!isBooxDevice || localRect.isEmpty) return false
        val left = localRect.left.coerceAtLeast(0)
        val top = localRect.top.coerceAtLeast(0)
        val right = localRect.right.coerceAtMost(targetView.width)
        val bottom = localRect.bottom.coerceAtMost(targetView.height)
        val width = right - left
        val height = bottom - top
        if (width <= 0 || height <= 0) return false

        val controllerCandidates = listOf(
            "com.onyx.android.sdk.api.device.epd.EpdController" to "com.onyx.android.sdk.api.device.epd.UpdateMode",
            "com.onyx.android.sdk.device.EpdController" to "com.onyx.android.sdk.device.EpdController\$UpdateMode",
        )
        val modeNames = listOf("GU_FAST", "GU", "DU", "REGAL")

        for ((controllerName, modeClassName) in controllerCandidates) {
            try {
                val controllerClass = Class.forName(controllerName)
                val modeClass = Class.forName(modeClassName)
                val mode = resolveEnumConstant(modeClass, modeNames) ?: continue

                // 1. Preferred: EpdController.refreshScreenRegion(View, left, top, width, height, UpdateMode)
                try {
                    val m = controllerClass.getMethod(
                        "refreshScreenRegion",
                        View::class.java,
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                        modeClass,
                    )
                    m.invoke(null, targetView, left, top, width, height, mode)
                    return true
                } catch (_: NoSuchMethodException) {
                    // Fall through to invalidate overload.
                }

                // 2. Fallback: EpdController.invalidate(View, left, top, right, bottom, UpdateMode)
                try {
                    val m = controllerClass.getMethod(
                        "invalidate",
                        View::class.java,
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                        modeClass,
                    )
                    m.invoke(null, targetView, left, top, right, bottom, mode)
                    return true
                } catch (_: NoSuchMethodException) {
                    // Try next controller candidate.
                }
            } catch (_: Throwable) {
                // Try next candidate.
            }
        }
        return false
    }

    private fun resolveEnumConstant(enumClass: Class<*>, names: List<String>): Any? {
        val constants = enumClass.enumConstants ?: return null
        for (name in names) {
            val match = constants.firstOrNull { (it as? Enum<*>)?.name == name }
            if (match != null) return match
        }
        return constants.firstOrNull()
    }

    private const val DEFAULT_BOOX_MAX_PRESSURE = 4096f
}
