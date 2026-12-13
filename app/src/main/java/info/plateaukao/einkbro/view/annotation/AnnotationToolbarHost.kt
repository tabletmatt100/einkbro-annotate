package info.plateaukao.einkbro.view.annotation

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.FrameLayout

/**
 * Full-screen overlay host for the floating [AnnotationToolbar] ComposeView.
 *
 * Only dispatches touch, hover, and generic motion events that start inside the
 * active toolbar or slider bounds (or while a drag gesture is in progress).
 * All other events immediately return false so [AnnotationOverlayView] and the
 * underlying WebView receive stylus, hover, and finger input untouched.
 */
class AnnotationToolbarHost @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    var activeLocalRects: List<Rect> = emptyList()
    var isDraggingToolbar: Boolean = false
    var isFullScreenModalOpen: Boolean = false

    private var trackingTouchSequence: Boolean = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (isFullScreenModalOpen) {
            return super.dispatchTouchEvent(ev)
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = isDraggingToolbar || isInsideActiveRects(ev.x, ev.y)
                trackingTouchSequence = hit
                if (!hit) return false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!trackingTouchSequence && !isDraggingToolbar) return false
                val handled = super.dispatchTouchEvent(ev)
                trackingTouchSequence = false
                return handled
            }
            else -> {
                if (!trackingTouchSequence && !isDraggingToolbar) return false
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        if (isFullScreenModalOpen) return super.dispatchHoverEvent(event)
        if (!isDraggingToolbar && !isInsideActiveRects(event.x, event.y)) {
            return false
        }
        return super.dispatchHoverEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (isFullScreenModalOpen) return super.dispatchGenericMotionEvent(event)
        if (!isDraggingToolbar && !isInsideActiveRects(event.x, event.y)) {
            return false
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun isInsideActiveRects(x: Float, y: Float): Boolean {
        val ix = x.toInt()
        val iy = y.toInt()
        return activeLocalRects.any { it.contains(ix, iy) }
    }
}
