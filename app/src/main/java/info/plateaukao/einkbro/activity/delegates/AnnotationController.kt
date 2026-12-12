package info.plateaukao.einkbro.activity.delegates

import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import info.plateaukao.einkbro.activity.BrowserState
import info.plateaukao.einkbro.annotation.AnnotationJson
import info.plateaukao.einkbro.annotation.AnnotationRepository
import info.plateaukao.einkbro.annotation.AnnotationStroke
import info.plateaukao.einkbro.annotation.AnnotationTool
import info.plateaukao.einkbro.annotation.AnnotationUrlNormalizer
import info.plateaukao.einkbro.annotation.StrokePoint
import info.plateaukao.einkbro.preference.ConfigManager
import info.plateaukao.einkbro.view.EBWebView
import info.plateaukao.einkbro.view.annotation.AnnotationOverlayView
import info.plateaukao.einkbro.view.annotation.AnnotationToolbar
import info.plateaukao.einkbro.view.annotation.ViewportMetrics
import info.plateaukao.einkbro.view.annotation.findErasedStrokeIds
import info.plateaukao.einkbro.view.annotation.screenToPage
import info.plateaukao.einkbro.view.annotation.simplifyPoints
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import java.util.UUID

class AnnotationController(
    private val activity: FragmentActivity,
    private val state: BrowserState,
    private val config: ConfigManager,
    private val repository: AnnotationRepository,
    private val onAnnotationModeChanged: () -> Unit = {},
) {
    var isAnnotating: Boolean = false
        private set

    private var activeTool by mutableStateOf(AnnotationTool.PEN)
    private var penWidthIndex by mutableIntStateOf(1)
    private var isInkVisible by mutableStateOf(true)
    private var canUndo by mutableStateOf(false)

    private var currentUrl: String? = null
    private val currentStrokes = mutableListOf<AnnotationStroke>()
    private val undoStack = ArrayDeque<AnnotationStroke>()

    private var previousSwipeRefreshEnabled: Boolean? = null
    private var isToolbarContentSet = false

    private val overlayView: AnnotationOverlayView
        get() = state.binding.activityMainContent.annotationOverlayView

    private val toolbarView: ComposeView
        get() = state.binding.activityMainContent.annotationToolbarView

    fun toggleAnnotationMode() {
        if (isAnnotating) {
            exitAnnotationMode()
        } else {
            enterAnnotationMode()
        }
    }

    fun enterAnnotationMode() {
        if (isAnnotating || !state.isWebViewInitialized) return
        isAnnotating = true

        previousSwipeRefreshEnabled = state.swipeRefreshLayout.isEnabled
        state.swipeRefreshLayout.isEnabled = false

        val overlay = overlayView
        overlay.onRawStrokeFinished = { rawPoints, tool, colorHex, widthPx ->
            handleRawStrokeFinished(rawPoints, tool, colorHex, widthPx)
        }
        overlay.onRawEraseFinished = { rawPoints ->
            handleRawEraseFinished(rawPoints)
        }
        syncOverlayStyle()

        ensureToolbarContent()
        overlay.visibility = View.VISIBLE
        toolbarView.visibility = View.VISIBLE
        overlay.startAnnotationSession()

        loadAnnotationsForWebView(state.ebWebView, state.ebWebView.url, forceInject = true)
        onAnnotationModeChanged()
    }

    fun exitAnnotationMode() {
        if (!isAnnotating) return
        isAnnotating = false

        overlayView.stopAnnotationSession()
        overlayView.visibility = View.GONE
        toolbarView.visibility = View.GONE

        state.swipeRefreshLayout.isEnabled =
            previousSwipeRefreshEnabled ?: config.browser.enablePullToRefresh
        previousSwipeRefreshEnabled = null

        onAnnotationModeChanged()
    }

    fun onPageFinished(webView: EBWebView, url: String?) {
        loadAnnotationsForWebView(webView, url, forceInject = isAnnotating)
    }

    fun onTabSwitched(webView: EBWebView) {
        loadAnnotationsForWebView(webView, webView.url, forceInject = isAnnotating)
    }

    fun onPause() {
        if (isAnnotating) {
            overlayView.pauseRawDrawing()
        }
    }

    fun onResume() {
        if (isAnnotating) {
            overlayView.resumeRawDrawing()
        }
    }

    fun onDestroy() {
        if (isAnnotating) {
            exitAnnotationMode()
        }
    }

    private fun ensureToolbarContent() {
        if (isToolbarContentSet) return
        isToolbarContentSet = true
        toolbarView.setContent {
            AnnotationToolbar(
                activeTool = activeTool,
                penWidthIndex = penWidthIndex,
                canUndo = canUndo,
                isInkVisible = isInkVisible,
                onSelectTool = { tool ->
                    activeTool = tool
                    syncOverlayStyle()
                },
                onCyclePenWidth = {
                    penWidthIndex = (penWidthIndex + 1) % PEN_WIDTHS_CSS.size
                    syncOverlayStyle()
                },
                onUndo = { undoLastStroke() },
                onToggleInkVisibility = { toggleInkVisibility() },
                onClearPage = { clearCurrentPage() },
                onClose = { exitAnnotationMode() },
                onBoundsChanged = { rect ->
                    overlayView.setExcludeRects(listOf(rect))
                },
            )
        }
    }

    private fun syncOverlayStyle() {
        val density = activity.resources.displayMetrics.density.coerceAtLeast(1f)
        val overlay = overlayView
        overlay.currentTool = activeTool
        overlay.strokeColorHex = currentColorHex(activeTool)
        overlay.strokeWidthPx = currentCssWidth(activeTool) * density
    }

    private fun currentCssWidth(tool: AnnotationTool): Float = when (tool) {
        AnnotationTool.HIGHLIGHTER -> HIGHLIGHTER_WIDTH_CSS
        AnnotationTool.PEN, AnnotationTool.ERASER ->
            PEN_WIDTHS_CSS[penWidthIndex.coerceIn(0, PEN_WIDTHS_CSS.lastIndex)]
    }

    private fun currentColorHex(tool: AnnotationTool): String = when (tool) {
        AnnotationTool.HIGHLIGHTER -> HIGHLIGHTER_COLOR_HEX
        AnnotationTool.PEN, AnnotationTool.ERASER -> PEN_COLOR_HEX
    }

    private fun isSkippableUrl(url: String?): Boolean =
        url.isNullOrBlank() || url == "about:blank" || url.startsWith("einkbro://")

    private fun currentWebViewOrNull(): EBWebView? =
        if (state.isWebViewInitialized) state.ebWebView else null

    private fun loadAnnotationsForWebView(
        webView: EBWebView,
        url: String?,
        forceInject: Boolean,
    ) {
        if (isSkippableUrl(url)) {
            if (webView === currentWebViewOrNull()) {
                currentUrl = null
                currentStrokes.clear()
                undoStack.clear()
                canUndo = false
            }
            return
        }
        val targetUrl = url ?: return

        activity.lifecycleScope.launch {
            val strokes = withContext(Dispatchers.IO) {
                repository.loadStrokes(targetUrl)
            }
            if (activity.isDestroyed) return@launch

            val liveUrl = webView.url
            if (liveUrl != null &&
                AnnotationUrlNormalizer.normalize(liveUrl) != AnnotationUrlNormalizer.normalize(targetUrl)
            ) {
                return@launch
            }

            if (webView === currentWebViewOrNull()) {
                currentUrl = targetUrl
                currentStrokes.clear()
                currentStrokes.addAll(strokes)
                undoStack.clear()
                undoStack.addAll(strokes)
                canUndo = undoStack.isNotEmpty()
            }

            if (strokes.isNotEmpty() || forceInject) {
                val strokesJson = JSONObject.quote(AnnotationJson.encodeStrokes(strokes))
                val visible = isInkVisible
                webView.evaluateJsFile(OVERLAY_ASSET_FILE, withPrefix = false) {
                    webView.evaluateJavascript(
                        "if(window.__einkbroAnnotate){" +
                            "window.__einkbroAnnotate.setStrokes($strokesJson);" +
                            "window.__einkbroAnnotate.setVisible($visible);" +
                            "}",
                        null,
                    )
                }
            }
        }
    }

    private fun handleRawStrokeFinished(
        rawPoints: List<StrokePoint>,
        tool: AnnotationTool,
        colorHex: String,
        @Suppress("UNUSED_PARAMETER") widthPx: Float,
    ) {
        val webView = currentWebViewOrNull() ?: return
        val url = webView.url
        if (isSkippableUrl(url) || rawPoints.isEmpty()) return
        val targetUrl = url ?: return
        val cssWidth = currentCssWidth(tool)

        queryViewportMetrics(webView) { metrics, hasOverlay ->
            val mapped = rawPoints.map { pt ->
                val (px, py) = screenToPage(pt.x, pt.y, metrics)
                StrokePoint(px, py, pt.p)
            }
            val simplified = simplifyPoints(mapped)
            if (simplified.isEmpty()) return@queryViewportMetrics

            val stroke = AnnotationStroke(
                id = UUID.randomUUID().toString(),
                tool = tool.wireName,
                color = colorHex,
                width = cssWidth,
                points = simplified,
            )

            currentUrl = targetUrl
            currentStrokes.add(stroke)
            undoStack.addLast(stroke)
            canUndo = true

            val strokeJson = JSONObject.quote(AnnotationJson.encodeStroke(stroke))
            val pushJs = "if(window.__einkbroAnnotate){" +
                "window.__einkbroAnnotate.addStroke($strokeJson);" +
                "window.__einkbroAnnotate.setVisible($isInkVisible);" +
                "}"
            if (hasOverlay) {
                webView.evaluateJavascript(pushJs, null)
            } else {
                webView.evaluateJsFile(OVERLAY_ASSET_FILE, withPrefix = false) {
                    webView.evaluateJavascript(pushJs, null)
                }
            }

            activity.lifecycleScope.launch(Dispatchers.IO) {
                repository.addStroke(targetUrl, stroke)
            }
        }
    }

    private fun handleRawEraseFinished(rawPoints: List<StrokePoint>) {
        val webView = currentWebViewOrNull() ?: return
        val url = webView.url
        if (isSkippableUrl(url) || rawPoints.isEmpty() || currentStrokes.isEmpty()) return
        val targetUrl = url ?: return

        queryViewportMetrics(webView) { metrics, _ ->
            val mapped = rawPoints.map { pt ->
                val (px, py) = screenToPage(pt.x, pt.y, metrics)
                StrokePoint(px, py, pt.p)
            }
            val hitIds = findErasedStrokeIds(currentStrokes, mapped)
            if (hitIds.isEmpty()) return@queryViewportMetrics

            currentStrokes.removeAll { it.id in hitIds }
            undoStack.removeAll { it.id in hitIds }
            canUndo = undoStack.isNotEmpty()

            val removeCalls = hitIds.joinToString("") { id ->
                "window.__einkbroAnnotate.removeStroke(${JSONObject.quote(id)});"
            }
            webView.evaluateJavascript(
                "if(window.__einkbroAnnotate){$removeCalls}",
                null,
            )

            activity.lifecycleScope.launch(Dispatchers.IO) {
                repository.removeStrokes(targetUrl, hitIds)
            }
        }
    }

    private fun undoLastStroke() {
        val webView = currentWebViewOrNull() ?: return
        val last = undoStack.removeLastOrNull() ?: return
        currentStrokes.removeAll { it.id == last.id }
        canUndo = undoStack.isNotEmpty()

        val idLiteral = JSONObject.quote(last.id)
        webView.evaluateJavascript(
            "if(window.__einkbroAnnotate){window.__einkbroAnnotate.removeStroke($idLiteral);}",
            null,
        )

        val targetUrl = currentUrl ?: webView.url
        if (!isSkippableUrl(targetUrl)) {
            val url = targetUrl ?: return
            activity.lifecycleScope.launch(Dispatchers.IO) {
                repository.removeStroke(url, last.id)
            }
        }
    }

    private fun toggleInkVisibility() {
        isInkVisible = !isInkVisible
        val webView = currentWebViewOrNull() ?: return
        webView.evaluateJavascript(
            "if(window.__einkbroAnnotate){window.__einkbroAnnotate.setVisible($isInkVisible);}",
            null,
        )
    }

    private fun clearCurrentPage() {
        val webView = currentWebViewOrNull() ?: return
        currentStrokes.clear()
        undoStack.clear()
        canUndo = false

        webView.evaluateJavascript(
            "if(window.__einkbroAnnotate){window.__einkbroAnnotate.clearAll();}",
            null,
        )

        val targetUrl = currentUrl ?: webView.url
        if (!isSkippableUrl(targetUrl)) {
            val url = targetUrl ?: return
            activity.lifecycleScope.launch(Dispatchers.IO) {
                repository.clearPage(url)
            }
        }
    }

    private fun queryViewportMetrics(
        webView: EBWebView,
        onResult: (metrics: ViewportMetrics, hasOverlay: Boolean) -> Unit,
    ) {
        webView.evaluateJavascript(
            "window.__einkbroAnnotate ? window.__einkbroAnnotate.getViewportMetrics() : ''"
        ) { raw ->
            val parsed = parseViewportMetrics(raw, webView.width)
            if (parsed != null) {
                onResult(parsed, true)
            } else {
                onResult(fallbackViewportMetrics(webView), false)
            }
        }
    }

    private fun parseViewportMetrics(raw: String?, viewWidthPx: Int): ViewportMetrics? {
        if (raw.isNullOrBlank() || raw == "null" || raw == "\"\"") return null
        return try {
            val token = JSONTokener(raw).nextValue()
            val obj = when (token) {
                is String -> if (token.isBlank()) null else JSONObject(token)
                is JSONObject -> token
                else -> null
            } ?: return null

            val innerWidth = obj.optDouble("innerWidth", 0.0).toFloat()
            if (innerWidth <= 0f) return null
            val scrollX = obj.optDouble("scrollX", 0.0).toFloat()
            val scrollY = obj.optDouble("scrollY", 0.0).toFloat()
            ViewportMetrics(
                scrollX = scrollX,
                scrollY = scrollY,
                viewWidthPx = viewWidthPx,
                innerWidthCss = innerWidth,
            )
        } catch (_: Throwable) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun fallbackViewportMetrics(webView: EBWebView): ViewportMetrics {
        val scale = webView.scale.takeIf { it > 0f }
            ?: activity.resources.displayMetrics.density.takeIf { it > 0f }
            ?: 1f
        val widthPx = webView.width
        val innerWidthCss = if (widthPx > 0) widthPx / scale else 0f
        return ViewportMetrics(
            scrollX = webView.scrollX / scale,
            scrollY = webView.scrollY / scale,
            viewWidthPx = widthPx,
            innerWidthCss = innerWidthCss,
        )
    }

    companion object {
        private const val OVERLAY_ASSET_FILE = "annotation_overlay.js"
        private val PEN_WIDTHS_CSS = floatArrayOf(2.5f, 4.5f, 8f)
        private const val HIGHLIGHTER_WIDTH_CSS = 16f
        private const val PEN_COLOR_HEX = "#000000"
        private const val HIGHLIGHTER_COLOR_HEX = "#888888"
    }
}
