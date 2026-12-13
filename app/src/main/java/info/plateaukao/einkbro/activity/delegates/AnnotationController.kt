package info.plateaukao.einkbro.activity.delegates

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import info.plateaukao.einkbro.annotation.PassthroughSiteMatcher
import info.plateaukao.einkbro.annotation.PassthroughSiteStore
import info.plateaukao.einkbro.annotation.StrokePoint
import info.plateaukao.einkbro.preference.ConfigManager
import info.plateaukao.einkbro.view.EBWebView
import info.plateaukao.einkbro.view.annotation.AnnotationOverlayView
import info.plateaukao.einkbro.view.annotation.AnnotationToolbar
import info.plateaukao.einkbro.view.annotation.AnnotationToolbarHost
import info.plateaukao.einkbro.view.annotation.DEFAULT_END_TAPER
import info.plateaukao.einkbro.view.annotation.DEFAULT_LEAD_IN_TRIM_RATIO
import info.plateaukao.einkbro.view.annotation.DEFAULT_MIN_CONTACT_PRESSURE
import info.plateaukao.einkbro.view.annotation.DEFAULT_PRESSURE_SENSITIVITY
import info.plateaukao.einkbro.view.annotation.DEFAULT_SMOOTHING
import info.plateaukao.einkbro.view.annotation.DEFAULT_TAIL_TRIM_RATIO
import info.plateaukao.einkbro.view.annotation.DEFAULT_VELOCITY_THINNING
import info.plateaukao.einkbro.view.annotation.END_TAPER_MAX
import info.plateaukao.einkbro.view.annotation.END_TAPER_MIN
import info.plateaukao.einkbro.view.annotation.HIGHLIGHTER_WIDTH_MAX_CSS
import info.plateaukao.einkbro.view.annotation.HIGHLIGHTER_WIDTH_MIN_CSS
import info.plateaukao.einkbro.view.annotation.HandwritingSettings
import info.plateaukao.einkbro.view.annotation.LEAD_IN_TRIM_MAX
import info.plateaukao.einkbro.view.annotation.LEAD_IN_TRIM_MIN
import info.plateaukao.einkbro.view.annotation.MIN_CONTACT_PRESSURE_MAX
import info.plateaukao.einkbro.view.annotation.MIN_CONTACT_PRESSURE_MIN
import info.plateaukao.einkbro.view.annotation.PEN_WIDTH_MAX_CSS
import info.plateaukao.einkbro.view.annotation.PEN_WIDTH_MIN_CSS
import info.plateaukao.einkbro.view.annotation.PRESSURE_SENSITIVITY_MAX
import info.plateaukao.einkbro.view.annotation.PRESSURE_SENSITIVITY_MIN
import info.plateaukao.einkbro.view.annotation.SMOOTHING_MAX
import info.plateaukao.einkbro.view.annotation.SMOOTHING_MIN
import info.plateaukao.einkbro.view.annotation.TAIL_TRIM_RATIO_MAX
import info.plateaukao.einkbro.view.annotation.TAIL_TRIM_RATIO_MIN
import info.plateaukao.einkbro.view.annotation.VELOCITY_THINNING_MAX
import info.plateaukao.einkbro.view.annotation.VELOCITY_THINNING_MIN
import info.plateaukao.einkbro.view.annotation.ViewportMetrics
import info.plateaukao.einkbro.view.annotation.findErasedStrokeIds
import info.plateaukao.einkbro.view.annotation.processPenStroke
import info.plateaukao.einkbro.view.annotation.screenToPage
import info.plateaukao.einkbro.view.annotation.screenToViewport
import info.plateaukao.einkbro.view.annotation.simplifyPoints
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Locale
import java.util.UUID

class AnnotationController(
    private val activity: FragmentActivity,
    private val state: BrowserState,
    private val config: ConfigManager,
    private val repository: AnnotationRepository,
    private val passthroughSiteStore: PassthroughSiteStore,
    private val onAnnotationModeChanged: () -> Unit = {},
) {
    var isAnnotating: Boolean = false
        private set

    private val annotationPrefs by lazy {
        activity.getSharedPreferences(ANNOTATION_PREFS_NAME, Context.MODE_PRIVATE)
    }

    private var activeTool by mutableStateOf(AnnotationTool.PEN)
    private var penWidthCss by mutableFloatStateOf(
        annotationPrefs.getFloat(KEY_PEN_WIDTH_CSS, DEFAULT_PEN_WIDTH_CSS)
            .coerceIn(PEN_WIDTH_MIN_CSS, PEN_WIDTH_MAX_CSS)
    )
    private var highlighterWidthCss by mutableFloatStateOf(
        annotationPrefs.getFloat(KEY_HIGHLIGHTER_WIDTH_CSS, DEFAULT_HIGHLIGHTER_WIDTH_CSS)
            .coerceIn(HIGHLIGHTER_WIDTH_MIN_CSS, HIGHLIGHTER_WIDTH_MAX_CSS)
    )
    private var isWidthSliderOpen by mutableStateOf(false)
    private var widthSliderTool by mutableStateOf(AnnotationTool.PEN)
    private var isPressureSettingsOpen by mutableStateOf(false)
    private var isCompareOpen by mutableStateOf(false)
    private var handwritingSettings by mutableStateOf(
        HandwritingSettings(
            pressureSensitivity = annotationPrefs.getFloat(
                KEY_PRESSURE_SENSITIVITY,
                if (annotationPrefs.getBoolean(KEY_PRESSURE_SENSITIVE, true)) DEFAULT_PRESSURE_SENSITIVITY else 0f,
            ).coerceIn(PRESSURE_SENSITIVITY_MIN, PRESSURE_SENSITIVITY_MAX),
            minContactPressure = annotationPrefs.getFloat(KEY_MIN_CONTACT_PRESSURE, DEFAULT_MIN_CONTACT_PRESSURE)
                .coerceIn(MIN_CONTACT_PRESSURE_MIN, MIN_CONTACT_PRESSURE_MAX),
            tailTrimRatio = annotationPrefs.getFloat(KEY_TAIL_TRIM_RATIO, DEFAULT_TAIL_TRIM_RATIO)
                .coerceIn(TAIL_TRIM_RATIO_MIN, TAIL_TRIM_RATIO_MAX),
            leadInTrimRatio = annotationPrefs.getFloat(KEY_LEAD_IN_TRIM_RATIO, DEFAULT_LEAD_IN_TRIM_RATIO)
                .coerceIn(LEAD_IN_TRIM_MIN, LEAD_IN_TRIM_MAX),
            smoothing = annotationPrefs.getFloat(KEY_SMOOTHING, DEFAULT_SMOOTHING)
                .coerceIn(SMOOTHING_MIN, SMOOTHING_MAX),
            velocityThinning = annotationPrefs.getFloat(KEY_VELOCITY_THINNING, DEFAULT_VELOCITY_THINNING)
                .coerceIn(VELOCITY_THINNING_MIN, VELOCITY_THINNING_MAX),
            endTaper = annotationPrefs.getFloat(KEY_END_TAPER, DEFAULT_END_TAPER)
                .coerceIn(END_TAPER_MIN, END_TAPER_MAX),
        )
    )
    private var compareOldSettings by mutableStateOf(HandwritingSettings())
    private var passthroughHostWidthCss: Float? = null
    private var isInkVisible by mutableStateOf(true)
    private var canUndo by mutableStateOf(false)
    private var isPassthroughMode by mutableStateOf(false)
    private var isToolbarVisible by mutableStateOf(false)
    private var wasAutoPassthrough = false
    private var dismissedAutoPassthroughKey: String? = null

    private var lastToolbarWindowRects: List<Rect> = emptyList()
    private var lastToolbarLocalRects: List<Rect> = emptyList()

    private var currentUrl: String? = null
    private val currentStrokes = mutableListOf<AnnotationStroke>()
    private val undoStack = ArrayDeque<AnnotationStroke>()

    private var previousSwipeRefreshEnabled: Boolean? = null
    private var isToolbarContentSet = false

    private val overlayView: AnnotationOverlayView
        get() = state.binding.activityMainContent.annotationOverlayView

    private val toolbarHost: AnnotationToolbarHost
        get() = state.binding.activityMainContent.annotationToolbarHost

    private val toolbarView: ComposeView
        get() = state.binding.activityMainContent.annotationToolbarView

    fun toggleAnnotationMode() {
        if (isAnnotating) {
            if (!isPassthroughMode && !isToolbarVisible) {
                updateToolbarVisibility(true)
            } else {
                exitAnnotationMode()
            }
        } else {
            val isPassthrough = passthroughSiteStore.isPassthroughSite(currentWebViewOrNull()?.url)
            enterAnnotationMode(
                passthrough = isPassthrough,
                auto = false,
                showToolbar = !isPassthrough,
            )
        }
    }

    fun showToolbarOrEnterAnnotationMode() {
        if (isAnnotating) {
            updateToolbarVisibility(true)
        } else {
            val isPassthrough = passthroughSiteStore.isPassthroughSite(currentWebViewOrNull()?.url)
            enterAnnotationMode(
                passthrough = isPassthrough,
                auto = false,
                showToolbar = true,
            )
        }
    }

    fun enterAnnotationMode(
        passthrough: Boolean = false,
        auto: Boolean = false,
        showToolbar: Boolean = !passthrough,
    ) {
        if (isAnnotating || !state.isWebViewInitialized) return
        isAnnotating = true
        isPassthroughMode = passthrough
        wasAutoPassthrough = auto
        if (passthrough && activeTool == AnnotationTool.HIGHLIGHTER) {
            activeTool = AnnotationTool.PEN
        }

        previousSwipeRefreshEnabled = state.swipeRefreshLayout.isEnabled
        state.swipeRefreshLayout.isEnabled = false

        val overlay = overlayView
        overlay.deferBufferReset = passthrough
        overlay.onRawStrokeStarted = {
            if (isWidthSliderOpen) {
                isWidthSliderOpen = false
            }
            if (isPressureSettingsOpen) {
                isPressureSettingsOpen = false
            }
        }
        overlay.onRawStrokeFinished = { rawPoints, tool, colorHex, widthPx ->
            handleRawStrokeFinished(rawPoints, tool, colorHex, widthPx)
        }
        overlay.onRawEraseFinished = { rawPoints ->
            handleRawEraseFinished(rawPoints)
        }
        overlay.onStylusHoverClick = { rawX, rawY ->
            handleStylusHoverClick(rawX, rawY)
        }
        syncOverlayStyle()

        overlay.visibility = View.VISIBLE
        updateToolbarVisibility(showToolbar)
        overlay.startAnnotationSession()

        if (passthrough) {
            state.ebWebView.evaluateJsFile(PASSTHROUGH_ASSET_FILE, withPrefix = false) {
                syncPassthroughHostStyle(state.ebWebView)
            }
        } else {
            passthroughHostWidthCss = null
            loadAnnotationsForWebView(state.ebWebView, state.ebWebView.url, forceInject = true)
        }
        onAnnotationModeChanged()
    }

    fun exitAnnotationMode(userDismissed: Boolean = true) {
        if (!isAnnotating) return
        if (userDismissed && isPassthroughMode) {
            dismissedAutoPassthroughKey =
                PassthroughSiteMatcher.normalizeSiteKey(currentWebViewOrNull()?.url.orEmpty())
        }
        isAnnotating = false
        isPassthroughMode = false
        wasAutoPassthrough = false
        passthroughHostWidthCss = null
        isCompareOpen = false
        toolbarHost.isFullScreenModalOpen = false

        updateToolbarVisibility(false)
        overlayView.deferBufferReset = false
        overlayView.stopAnnotationSession()
        overlayView.visibility = View.GONE

        state.swipeRefreshLayout.isEnabled =
            previousSwipeRefreshEnabled ?: config.browser.enablePullToRefresh
        previousSwipeRefreshEnabled = null

        onAnnotationModeChanged()
    }

    fun onPageFinished(webView: EBWebView, url: String?) {
        loadAnnotationsForWebView(webView, url, forceInject = isAnnotating && !isPassthroughMode)
        syncPassthroughForWebView(webView, url)
    }

    fun onTabSwitched(webView: EBWebView) {
        loadAnnotationsForWebView(
            webView,
            webView.url,
            forceInject = isAnnotating && !isPassthroughMode,
        )
        syncPassthroughForWebView(webView, webView.url)
    }

    fun onPause() {
        if (isAnnotating) {
            overlayView.pauseRawDrawing()
        }
    }

    fun onResume() {
        if (isAnnotating) {
            overlayView.resumeRawDrawing()
        } else {
            currentWebViewOrNull()?.let { webView ->
                syncPassthroughForWebView(webView, webView.url)
            }
        }
    }

    fun onDestroy() {
        if (isAnnotating) {
            exitAnnotationMode(userDismissed = false)
        }
    }

    private fun syncPassthroughForWebView(webView: EBWebView, url: String?) {
        if (webView !== currentWebViewOrNull()) return
        val isConfigured = passthroughSiteStore.isPassthroughSite(url)
        val siteKey = url?.let { PassthroughSiteMatcher.normalizeSiteKey(it) }
        if (siteKey != dismissedAutoPassthroughKey) {
            dismissedAutoPassthroughKey = null
        }

        if (isConfigured) {
            if (!isAnnotating && dismissedAutoPassthroughKey != siteKey) {
                enterAnnotationMode(passthrough = true, auto = true, showToolbar = false)
            } else if (isAnnotating && isPassthroughMode) {
                webView.evaluateJsFile(PASSTHROUGH_ASSET_FILE, withPrefix = false) {
                    syncPassthroughHostStyle(webView)
                }
            }
        } else {
            if (isAnnotating && wasAutoPassthrough) {
                exitAnnotationMode(userDismissed = false)
            }
        }
    }

    private fun togglePassthroughForCurrentSite() {
        val webView = currentWebViewOrNull()
        val url = webView?.url
        if (url.isNullOrBlank() || isSkippableUrl(url)) {
            showPassthroughSitesDialog()
            return
        }

        val enabled = passthroughSiteStore.toggleSite(url)
        dismissedAutoPassthroughKey = null
        applyPassthroughModeState(webView, url, enabled)
    }

    private fun applyPassthroughModeState(
        webView: EBWebView,
        url: String?,
        enabled: Boolean,
    ) {
        isPassthroughMode = enabled
        wasAutoPassthrough = enabled
        overlayView.deferBufferReset = enabled
        if (enabled) {
            if (activeTool == AnnotationTool.HIGHLIGHTER) {
                activeTool = AnnotationTool.PEN
                syncOverlayStyle()
            }
            updateToolbarVisibility(false)
            webView.evaluateJsFile(PASSTHROUGH_ASSET_FILE, withPrefix = false) {
                syncPassthroughHostStyle(webView)
            }
        } else {
            passthroughHostWidthCss = null
            syncOverlayStyle()
            updateToolbarVisibility(true)
            loadAnnotationsForWebView(webView, url, forceInject = true)
        }
    }

    private fun syncCurrentTabPassthroughState() {
        val webView = currentWebViewOrNull() ?: return
        val url = webView.url
        val shouldPassthrough = passthroughSiteStore.isPassthroughSite(url)
        if (isAnnotating && shouldPassthrough != isPassthroughMode) {
            dismissedAutoPassthroughKey = null
            applyPassthroughModeState(webView, url, shouldPassthrough)
        }
    }

    private fun showPassthroughSitesDialog() {
        if (isAnnotating) {
            overlayView.pauseRawDrawing()
        }

        val density = activity.resources.displayMetrics.density.coerceAtLeast(1f)
        fun dp(value: Int): Int = (value * density).toInt()

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
        }

        val inputRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val currentUrl = currentWebViewOrNull()?.url
        val prefillHost = currentUrl
            ?.takeUnless { isSkippableUrl(it) || passthroughSiteStore.isPassthroughSite(it) }
            ?.let { PassthroughSiteMatcher.normalizeSiteKey(it) }
            .orEmpty()

        val input = EditText(activity).apply {
            hint = "e.g. 127.0.0.1:8080 or excalidraw.com"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            isSingleLine = true
            if (prefillHost.isNotEmpty()) {
                setText(prefillHost)
                setSelection(prefillHost.length)
            }
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f,
            )
        }

        val sitesContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
        }

        fun rebuildSiteList() {
            sitesContainer.removeAllViews()
            val sites = passthroughSiteStore.getSites()
            if (sites.isEmpty()) {
                val emptyView = TextView(activity).apply {
                    text = "No passthrough sites configured."
                    setTextColor(Color.parseColor("#666666"))
                    setPadding(dp(4), dp(8), dp(4), dp(8))
                }
                sitesContainer.addView(emptyView)
                return
            }

            for (site in sites) {
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(4), dp(4), dp(4), dp(4))
                }
                val label = TextView(activity).apply {
                    text = site
                    textSize = 15f
                    setTextColor(Color.parseColor("#111111"))
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f,
                    )
                }
                val removeButton = TextView(activity).apply {
                    text = "×"
                    textSize = 20f
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor("#333333"))
                    minWidth = dp(40)
                    minHeight = dp(40)
                    contentDescription = "Remove $site"
                    setOnClickListener {
                        if (passthroughSiteStore.removeSite(site)) {
                            rebuildSiteList()
                            syncCurrentTabPassthroughState()
                        }
                    }
                }
                row.addView(label)
                row.addView(removeButton)
                sitesContainer.addView(row)
            }
        }

        val addButton = Button(activity).apply {
            text = "Add"
            setOnClickListener {
                val raw = input.text?.toString().orEmpty()
                if (passthroughSiteStore.addSite(raw)) {
                    input.text?.clear()
                    rebuildSiteList()
                    syncCurrentTabPassthroughState()
                }
            }
        }

        inputRow.addView(input)
        inputRow.addView(addButton)
        root.addView(inputRow)

        val scrollView = ScrollView(activity).apply {
            addView(sitesContainer)
        }
        root.addView(scrollView)

        rebuildSiteList()

        AlertDialog.Builder(activity)
            .setTitle("Passthrough sites")
            .setView(root)
            .setPositiveButton("Done", null)
            .setOnDismissListener {
                if (isAnnotating) {
                    overlayView.resumeRawDrawing()
                }
            }
            .show()
    }

    private fun updateToolbarVisibility(visible: Boolean) {
        isToolbarVisible = visible
        if (!visible) {
            isWidthSliderOpen = false
            isPressureSettingsOpen = false
            isCompareOpen = false
            toolbarHost.isFullScreenModalOpen = false
            toolbarHost.isDraggingToolbar = false
            toolbarHost.activeLocalRects = emptyList()
            toolbarHost.visibility = View.GONE
            overlayView.setExcludeRects(emptyList())
        } else {
            ensureToolbarContent()
            toolbarHost.visibility = View.VISIBLE
            toolbarHost.activeLocalRects = lastToolbarLocalRects
            overlayView.setExcludeRects(lastToolbarWindowRects)
        }
    }

    private fun updatePenWidth(widthCss: Float) {
        val clamped = widthCss.coerceIn(PEN_WIDTH_MIN_CSS, PEN_WIDTH_MAX_CSS)
        penWidthCss = clamped
        annotationPrefs.edit().putFloat(KEY_PEN_WIDTH_CSS, clamped).apply()
        syncOverlayStyle()
    }

    private fun updateHighlighterWidth(widthCss: Float) {
        val clamped = widthCss.coerceIn(HIGHLIGHTER_WIDTH_MIN_CSS, HIGHLIGHTER_WIDTH_MAX_CSS)
        highlighterWidthCss = clamped
        annotationPrefs.edit().putFloat(KEY_HIGHLIGHTER_WIDTH_CSS, clamped).apply()
        syncOverlayStyle()
    }

    private fun updateHandwritingSettings(newSettings: HandwritingSettings) {
        val clamped = HandwritingSettings(
            pressureSensitivity = newSettings.pressureSensitivity.coerceIn(
                PRESSURE_SENSITIVITY_MIN,
                PRESSURE_SENSITIVITY_MAX,
            ),
            minContactPressure = newSettings.minContactPressure.coerceIn(
                MIN_CONTACT_PRESSURE_MIN,
                MIN_CONTACT_PRESSURE_MAX,
            ),
            tailTrimRatio = newSettings.tailTrimRatio.coerceIn(
                TAIL_TRIM_RATIO_MIN,
                TAIL_TRIM_RATIO_MAX,
            ),
            leadInTrimRatio = newSettings.leadInTrimRatio.coerceIn(
                LEAD_IN_TRIM_MIN,
                LEAD_IN_TRIM_MAX,
            ),
            smoothing = newSettings.smoothing.coerceIn(SMOOTHING_MIN, SMOOTHING_MAX),
            velocityThinning = newSettings.velocityThinning.coerceIn(
                VELOCITY_THINNING_MIN,
                VELOCITY_THINNING_MAX,
            ),
            endTaper = newSettings.endTaper.coerceIn(END_TAPER_MIN, END_TAPER_MAX),
        )
        handwritingSettings = clamped
        annotationPrefs.edit()
            .putFloat(KEY_PRESSURE_SENSITIVITY, clamped.pressureSensitivity)
            .putBoolean(KEY_PRESSURE_SENSITIVE, clamped.pressureSensitivity > 0f)
            .putFloat(KEY_MIN_CONTACT_PRESSURE, clamped.minContactPressure)
            .putFloat(KEY_TAIL_TRIM_RATIO, clamped.tailTrimRatio)
            .putFloat(KEY_LEAD_IN_TRIM_RATIO, clamped.leadInTrimRatio)
            .putFloat(KEY_SMOOTHING, clamped.smoothing)
            .putFloat(KEY_VELOCITY_THINNING, clamped.velocityThinning)
            .putFloat(KEY_END_TAPER, clamped.endTaper)
            .apply()
        syncOverlayStyle()
    }

    private fun openComparePlayground() {
        compareOldSettings = handwritingSettings
        isWidthSliderOpen = false
        isPressureSettingsOpen = false
        isCompareOpen = true
        toolbarHost.isFullScreenModalOpen = true
        overlayView.pauseRawDrawing()
        overlayView.visibility = View.GONE
    }

    private fun closeComparePlayground() {
        isCompareOpen = false
        toolbarHost.isFullScreenModalOpen = false
        if (isAnnotating) {
            overlayView.visibility = View.VISIBLE
            overlayView.resumeRawDrawing()
        }
    }

    private fun syncPassthroughHostStyle(webView: EBWebView) {
        if (!isAnnotating || !isPassthroughMode || webView !== currentWebViewOrNull()) return
        val js = "(function(){" +
            "if(typeof window.__einkbroInkWidth==='function') return window.__einkbroInkWidth();" +
            "if(typeof window.inkWidth==='number') return window.inkWidth;" +
            "return null;" +
            "})()"
        webView.evaluateJavascript(js) { raw ->
            val parsed = raw?.trim()?.toFloatOrNull()
            val valid = parsed?.takeIf { it.isFinite() && it in PEN_WIDTH_MIN_CSS..PEN_WIDTH_MAX_CSS }
            if (valid != passthroughHostWidthCss) {
                passthroughHostWidthCss = valid
                syncOverlayStyle()
            }
        }
    }

    private fun cyclePenWidthPreset() {
        val next = PEN_WIDTH_PRESETS_CSS.firstOrNull { it > penWidthCss + 0.05f }
            ?: PEN_WIDTH_PRESETS_CSS.first()
        updatePenWidth(next)
    }

    private fun ensureToolbarContent() {
        if (isToolbarContentSet) return
        isToolbarContentSet = true
        toolbarView.setContent {
            AnnotationToolbar(
                activeTool = activeTool,
                penWidthCss = if (isPassthroughMode) {
                    passthroughHostWidthCss ?: penWidthCss
                } else {
                    penWidthCss
                },
                highlighterWidthCss = highlighterWidthCss,
                isWidthSliderOpen = isWidthSliderOpen,
                widthSliderTool = widthSliderTool,
                isPressureSettingsOpen = isPressureSettingsOpen,
                handwritingSettings = handwritingSettings,
                isCompareOpen = isCompareOpen,
                compareOldSettings = compareOldSettings,
                canUndo = canUndo,
                isInkVisible = isInkVisible,
                onSelectTool = { tool ->
                    activeTool = tool
                    if (isWidthSliderOpen && tool != widthSliderTool) {
                        isWidthSliderOpen = false
                    }
                    syncOverlayStyle()
                },
                onCyclePenWidth = {
                    cyclePenWidthPreset()
                },
                onOpenWidthSlider = { tool ->
                    isPressureSettingsOpen = false
                    if (isWidthSliderOpen && widthSliderTool == tool) {
                        isWidthSliderOpen = false
                    } else {
                        widthSliderTool = tool
                        isWidthSliderOpen = true
                    }
                },
                onCloseWidthSlider = {
                    isWidthSliderOpen = false
                },
                onPenWidthChange = { newWidth ->
                    updatePenWidth(newWidth)
                },
                onHighlighterWidthChange = { newWidth ->
                    updateHighlighterWidth(newWidth)
                },
                onTogglePressureSettings = {
                    isWidthSliderOpen = false
                    isPressureSettingsOpen = !isPressureSettingsOpen
                },
                onClosePressureSettings = {
                    isPressureSettingsOpen = false
                },
                onHandwritingSettingsChange = { updated ->
                    updateHandwritingSettings(updated)
                },
                onOpenCompare = {
                    openComparePlayground()
                },
                onRevertCompare = {
                    updateHandwritingSettings(compareOldSettings)
                },
                onCloseCompare = {
                    closeComparePlayground()
                },
                onUndo = { undoLastStroke() },
                onToggleInkVisibility = { toggleInkVisibility() },
                onClearPage = { clearCurrentPage() },
                onClose = { exitAnnotationMode() },
                onHideToolbar = { updateToolbarVisibility(false) },
                onDragStateChanged = { dragging ->
                    toolbarHost.isDraggingToolbar = dragging
                    if (dragging) {
                        overlayView.pauseRawDrawing()
                    } else if (isAnnotating) {
                        overlayView.resumeRawDrawing()
                    }
                },
                onInteractiveBoundsChanged = { windowRects, localRects ->
                    lastToolbarWindowRects = windowRects
                    lastToolbarLocalRects = localRects
                    if (isToolbarVisible) {
                        toolbarHost.activeLocalRects = localRects
                        overlayView.setExcludeRects(windowRects)
                    }
                },
                isPassthroughMode = isPassthroughMode,
                onTogglePassthrough = { togglePassthroughForCurrentSite() },
                onManagePassthroughSites = { showPassthroughSitesDialog() },
            )
        }
    }

    private fun syncOverlayStyle() {
        val density = activity.resources.displayMetrics.density.coerceAtLeast(1f)
        val overlay = overlayView
        overlay.currentTool = activeTool
        overlay.pressureSensitive = handwritingSettings.pressureSensitivity > 0f
        overlay.strokeColorHex = currentColorHex(activeTool)
        val effectiveCssWidth = if (isPassthroughMode && activeTool == AnnotationTool.PEN) {
            passthroughHostWidthCss ?: currentCssWidth(activeTool)
        } else {
            currentCssWidth(activeTool)
        }
        overlay.strokeWidthPx = effectiveCssWidth * density
    }

    private fun currentCssWidth(tool: AnnotationTool): Float = when (tool) {
        AnnotationTool.HIGHLIGHTER -> highlighterWidthCss
        AnnotationTool.PEN, AnnotationTool.ERASER -> penWidthCss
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
        if (rawPoints.isEmpty()) return
        if (isPassthroughMode) {
            replayPassthroughStroke(
                webView = webView,
                rawPoints = rawPoints,
                isEraser = (tool == AnnotationTool.ERASER),
            )
            return
        }
        val url = webView.url
        if (isSkippableUrl(url)) return
        val targetUrl = url ?: return
        val cssWidth = currentCssWidth(tool)

        queryViewportMetrics(webView) { metrics, hasOverlay ->
            val mapped = rawPoints.map { pt ->
                val (px, py) = screenToPage(pt.x, pt.y, metrics)
                StrokePoint(px, py, pt.p)
            }
            val segments = if (tool == AnnotationTool.PEN) {
                processPenStroke(mapped, handwritingSettings)
            } else {
                listOf(simplifyPoints(mapped)).filter { it.isNotEmpty() }
            }
            if (segments.isEmpty()) {
                overlayView.finishAndRefreshBuffer(immediate = true)
                return@queryViewportMetrics
            }

            currentUrl = targetUrl
            for (simplified in segments) {
                val stroke = AnnotationStroke(
                    id = UUID.randomUUID().toString(),
                    tool = tool.wireName,
                    color = colorHex,
                    width = cssWidth,
                    points = simplified,
                )

                currentStrokes.add(stroke)
                undoStack.addLast(stroke)
                canUndo = true

                val strokeJson = JSONObject.quote(AnnotationJson.encodeStroke(stroke))
                val pushJs = "(function(){" +
                    "if(!window.__einkbroAnnotate) return null;" +
                    "var a=window.__einkbroAnnotate.addStroke($strokeJson);" +
                    "window.__einkbroAnnotate.setVisible($isInkVisible);" +
                    "return a;" +
                    "})()"
                val onPushComplete: (String?) -> Unit = { rawAnchor ->
                    val anchor = parseReturnedAnchor(rawAnchor)
                    val persistedStroke = if (anchor != null) stroke.copy(anchor = anchor) else stroke
                    if (anchor != null) {
                        val idx = currentStrokes.indexOfFirst { it.id == stroke.id }
                        if (idx >= 0) {
                            currentStrokes[idx] = persistedStroke
                        }
                        val undoIdx = undoStack.indexOfFirst { it.id == stroke.id }
                        if (undoIdx >= 0) {
                            undoStack[undoIdx] = persistedStroke
                        }
                    }
                    activity.lifecycleScope.launch(Dispatchers.IO) {
                        repository.addStroke(targetUrl, persistedStroke)
                    }
                }
                if (hasOverlay) {
                    webView.evaluateJavascript(pushJs, onPushComplete)
                } else {
                    webView.evaluateJsFile(OVERLAY_ASSET_FILE, withPrefix = false) {
                        webView.evaluateJavascript(pushJs, onPushComplete)
                    }
                }
            }
        }
    }

    private fun handleRawEraseFinished(rawPoints: List<StrokePoint>) {
        val webView = currentWebViewOrNull() ?: return
        if (rawPoints.isEmpty()) return
        if (isPassthroughMode) {
            replayPassthroughStroke(
                webView = webView,
                rawPoints = rawPoints,
                isEraser = true,
            )
            return
        }
        val url = webView.url
        if (isSkippableUrl(url) || currentStrokes.isEmpty()) return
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

    private fun handleStylusHoverClick(rawX: Float, rawY: Float) {
        if (!isPassthroughMode) return
        val webView = currentWebViewOrNull() ?: return

        queryViewportMetrics(webView) { metrics, _ ->
            val (vx, vy) = screenToViewport(rawX, rawY, metrics)
            val xStr = String.format(Locale.US, "%.2f", if (vx.isFinite()) vx else 0f)
            val yStr = String.format(Locale.US, "%.2f", if (vy.isFinite()) vy else 0f)
            val call = "if(window.__einkbroPassthrough&&window.__einkbroPassthrough.dispatchHoverClick){" +
                "window.__einkbroPassthrough.dispatchHoverClick($xStr,$yStr);" +
                "true}else{false}"

            webView.evaluateJavascript(call) { result ->
                if (result != "true") {
                    webView.evaluateJsFile(PASSTHROUGH_ASSET_FILE, withPrefix = false) {
                        webView.evaluateJavascript(
                            "if(window.__einkbroPassthrough&&window.__einkbroPassthrough.dispatchHoverClick){" +
                                "window.__einkbroPassthrough.dispatchHoverClick($xStr,$yStr);" +
                                "}",
                            null,
                        )
                    }
                }
            }
        }
    }

    private fun replayPassthroughStroke(
        webView: EBWebView,
        rawPoints: List<StrokePoint>,
        isEraser: Boolean,
    ) {
        val rawBounds = computeRawBoundsPx(rawPoints, webView)
        queryViewportMetrics(webView) { metrics, _ ->
            val mapped = rawPoints.map { pt ->
                val (vx, vy) = screenToViewport(pt.x, pt.y, metrics)
                StrokePoint(vx, vy, pt.p)
            }
            val segments = if (!isEraser) {
                processPenStroke(mapped, handwritingSettings, minDistanceCss = 1.0f)
            } else {
                listOf(simplifyPoints(mapped, minDistanceCss = 1.0f)).filter { it.isNotEmpty() }
            }

            if (segments.isEmpty()) {
                overlayView.refreshStrokeRegion(webView, rawBounds, forceFullReset = false)
                return@queryViewportMetrics
            }

            val replayBody = segments.joinToString("") { seg ->
                val pointsJson = encodePassthroughPoints(seg)
                "window.__einkbroPassthrough.replayStroke($pointsJson,$isEraser);"
            }
            val replayCall = "if(window.__einkbroPassthrough){$replayBody;true}else{false}"
            val fallbackCall = "if(window.__einkbroPassthrough){$replayBody}"

            webView.evaluateJavascript(replayCall) { result ->
                if (result == "true") {
                    schedulePassthroughBufferReset(webView, rawBounds, forceFullReset = isEraser)
                } else {
                    webView.evaluateJsFile(PASSTHROUGH_ASSET_FILE, withPrefix = false) {
                        webView.evaluateJavascript(fallbackCall) {
                            schedulePassthroughBufferReset(webView, rawBounds, forceFullReset = isEraser)
                        }
                    }
                }
            }
        }
    }

    private fun computeRawBoundsPx(rawPoints: List<StrokePoint>, targetView: View): Rect? {
        if (rawPoints.isEmpty() || targetView.width <= 0 || targetView.height <= 0) return null
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (pt in rawPoints) {
            if (!pt.x.isFinite() || !pt.y.isFinite()) continue
            if (pt.x < minX) minX = pt.x
            if (pt.y < minY) minY = pt.y
            if (pt.x > maxX) maxX = pt.x
            if (pt.y > maxY) maxY = pt.y
        }
        if (!minX.isFinite() || !minY.isFinite()) return null
        val density = activity.resources.displayMetrics.density.coerceAtLeast(1f)
        val pad = (20f * density).toInt()
        val left = (minX.toInt() - pad).coerceIn(0, targetView.width)
        val top = (minY.toInt() - pad).coerceIn(0, targetView.height)
        val right = (maxX.toInt() + pad).coerceIn(left, targetView.width)
        val bottom = (maxY.toInt() + pad).coerceIn(top, targetView.height)
        return if (right > left && bottom > top) Rect(left, top, right, bottom) else null
    }

    private fun schedulePassthroughBufferReset(
        webView: EBWebView,
        rawBounds: Rect?,
        forceFullReset: Boolean,
    ) {
        overlayView.postDelayed(
            { overlayView.refreshStrokeRegion(webView, rawBounds, forceFullReset = forceFullReset) },
            PASSTHROUGH_BUFFER_RESET_DELAY_MS,
        )
    }

    private fun encodePassthroughPoints(points: List<StrokePoint>): String = buildString {
        append('[')
        points.forEachIndexed { index, pt ->
            if (index > 0) append(',')
            val x = if (pt.x.isFinite()) pt.x else 0f
            val y = if (pt.y.isFinite()) pt.y else 0f
            val p = (if (pt.p.isFinite()) pt.p else 0.5f).coerceIn(0f, 1f)
            append('[')
            append(String.format(Locale.US, "%.2f", x))
            append(',')
            append(String.format(Locale.US, "%.2f", y))
            append(',')
            append(String.format(Locale.US, "%.3f", p))
            append(']')
        }
        append(']')
    }

    private fun queryViewportMetrics(
        webView: EBWebView,
        onResult: (metrics: ViewportMetrics, hasOverlay: Boolean) -> Unit,
    ) {
        webView.evaluateJavascript(
            "JSON.stringify({scrollX:window.scrollX||0,scrollY:window.scrollY||0,innerWidth:window.innerWidth||0,hasOverlay:!!window.__einkbroAnnotate})"
        ) { raw ->
            val parsed = parseViewportMetrics(raw, webView.width)
            if (parsed != null) {
                onResult(parsed.first, parsed.second)
            } else {
                onResult(fallbackViewportMetrics(webView), false)
            }
        }
    }

    private fun parseReturnedAnchor(raw: String?): info.plateaukao.einkbro.annotation.StrokeAnchor? {
        if (raw.isNullOrBlank() || raw == "null" || raw == "\"\"") return null
        return try {
            val token = JSONTokener(raw).nextValue()
            val jsonText = when (token) {
                is String -> token
                is JSONObject -> token.toString()
                else -> return null
            }
            AnnotationJson.decodeAnchor(jsonText)
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseViewportMetrics(
        raw: String?,
        viewWidthPx: Int,
    ): Pair<ViewportMetrics, Boolean>? {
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
            val hasOverlay = obj.optBoolean("hasOverlay", false)
            ViewportMetrics(
                scrollX = scrollX,
                scrollY = scrollY,
                viewWidthPx = viewWidthPx,
                innerWidthCss = innerWidth,
            ) to hasOverlay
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
        private const val PASSTHROUGH_ASSET_FILE = "annotation_passthrough.js"
        private const val PASSTHROUGH_BUFFER_RESET_DELAY_MS = 40L
        private const val ANNOTATION_PREFS_NAME = "einkbro_annotation_prefs"
        private const val KEY_PEN_WIDTH_CSS = "pen_width_css"
        private const val KEY_HIGHLIGHTER_WIDTH_CSS = "highlighter_width_css"
        private const val KEY_PRESSURE_SENSITIVE = "pressure_sensitive"
        private const val KEY_PRESSURE_SENSITIVITY = "pressure_sensitivity"
        private const val KEY_MIN_CONTACT_PRESSURE = "min_contact_pressure"
        private const val KEY_TAIL_TRIM_RATIO = "tail_trim_ratio"
        private const val KEY_LEAD_IN_TRIM_RATIO = "lead_in_trim_ratio"
        private const val KEY_SMOOTHING = "handwriting_smoothing"
        private const val KEY_VELOCITY_THINNING = "handwriting_velocity_thinning"
        private const val KEY_END_TAPER = "handwriting_end_taper"
        private val PEN_WIDTH_PRESETS_CSS = floatArrayOf(0.8f, 1.3f, 2.2f)
        private const val DEFAULT_PEN_WIDTH_CSS = 1.3f
        private const val DEFAULT_HIGHLIGHTER_WIDTH_CSS = 12f
        private const val PEN_COLOR_HEX = "#000000"
        private const val HIGHLIGHTER_COLOR_HEX = "#888888"
    }
}
