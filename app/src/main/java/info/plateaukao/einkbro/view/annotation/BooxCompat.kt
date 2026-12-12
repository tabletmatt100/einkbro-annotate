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

    fun initHiddenApiBypass() {
        if (isBooxDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                HiddenApiBypass.addHiddenApiExemptions("")
            } catch (_: Throwable) {
                // Best-effort exemption for Onyx SDK hidden API reflection.
            }
        }
    }
}
