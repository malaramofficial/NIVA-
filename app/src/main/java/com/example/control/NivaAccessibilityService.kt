package com.example.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class UiNodeSummary(
    val index: Int,
    val label: String,
    val viewId: String,
    val className: String,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val bounds: Rect
) {
    val centerX: Float get() = bounds.exactCenterX()
    val centerY: Float get() = bounds.exactCenterY()
}

data class ScreenSnapshot(
    val packageName: String,
    val elements: List<UiNodeSummary>
) {
    fun toCompactPromptText(): String = buildString {
        appendLine("Current foreground package: $packageName")
        appendLine("Visible UI elements:")
        elements.forEach { el ->
            val flags = buildList {
                if (el.clickable) add("clickable")
                if (el.editable) add("editable")
                if (el.scrollable) add("scrollable")
                if (el.checked) add("checked")
            }.joinToString(",")
            val idPart = if (el.viewId.isNotBlank()) " id=${el.viewId}" else ""
            appendLine("[${el.index}] ${el.className} \"${elLabelOrPlaceholder(el)}\"$idPart ($flags) @(${el.centerX.toInt()},${el.centerY.toInt()})")
        }
    }

    private fun elLabelOrPlaceholder(el: UiNodeSummary): String {
        return el.label.ifBlank { el.viewId.ifBlank { el.className } }
    }
}

class NivaAccessibilityService : AccessibilityService() {

    private var cursorOverlay: NivaCursorOverlay? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        cursorOverlay = NivaCursorOverlay(
            context = this,
            windowManager = wm,
            onStopRequested = {
                _stopRequestedEvents.tryEmit(Unit)
            }
        )
        activeService = this
        _isConnected.value = true
        Log.i(TAG, "NivaAccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        if (!pkg.isNullOrBlank()) {
            _currentPackage.value = pkg
        }
    }

    override fun onInterrupt() {
        cursorOverlay?.hideNow()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cursorOverlay?.hideNow()
        cursorOverlay = null
        if (activeService === this) {
            activeService = null
        }
        _isConnected.value = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cursorOverlay?.hideNow()
        cursorOverlay = null
        if (activeService === this) {
            activeService = null
        }
        _isConnected.value = false
        super.onDestroy()
    }

    fun showOverlayStatus(text: String) {
        cursorOverlay?.show(text)
    }

    fun updateOverlayStatus(text: String) {
        cursorOverlay?.updateStatus(text)
    }

    fun scheduleOverlayHide(delayMs: Long = 1_600L) {
        cursorOverlay?.scheduleHide(delayMs)
    }

    fun hideOverlayNow() {
        cursorOverlay?.hideNow()
    }

    fun readScreenSnapshot(): ScreenSnapshot {
        val dm = resources.displayMetrics
        val screenRect = Rect(0, 0, dm.widthPixels, dm.heightPixels)

        val root = selectBestApplicationRoot() ?: return ScreenSnapshot(_currentPackage.value, emptyList())
        val pkg = root.packageName?.toString().orEmpty().ifBlank { _currentPackage.value }
        val results = mutableListOf<UiNodeSummary>()

        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || results.size >= MAX_NODES || depth > 22) return
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val isVisibleOnScreen = node.isVisibleToUser &&
                !rect.isEmpty &&
                Rect.intersects(screenRect, rect) &&
                rect.width() >= 10 &&
                rect.height() >= 10

            val rawText = node.text?.toString()?.trim().orEmpty()
            val rawDesc = node.contentDescription?.toString()?.trim().orEmpty()
            val rawHint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                node.hintText?.toString()?.trim().orEmpty()
            } else {
                ""
            }
            var label = when {
                rawText.isNotEmpty() -> rawText
                rawDesc.isNotEmpty() -> rawDesc
                else -> rawHint
            }.take(80)

            val viewId = node.viewIdResourceName?.substringAfterLast('/')?.trim().orEmpty()
            val shortClass = node.className?.toString()?.substringAfterLast('.')?.trim().orEmpty()
            val isActionable = node.isClickable || node.isEditable || node.isCheckable || node.isScrollable

            if (label.isEmpty() && node.isClickable && node.childCount in 1..6) {
                label = collectDirectDescendantLabel(node).take(80)
            }

            if (isVisibleOnScreen && (isActionable || label.isNotEmpty())) {
                results.add(
                    UiNodeSummary(
                        index = results.size,
                        label = label,
                        viewId = viewId,
                        className = shortClass,
                        clickable = node.isClickable,
                        editable = node.isEditable,
                        scrollable = node.isScrollable,
                        checkable = node.isCheckable,
                        checked = node.isChecked,
                        bounds = rect
                    )
                )
            }

            for (i in 0 until node.childCount) {
                if (results.size >= MAX_NODES) break
                val child = node.getChild(i)
                visit(child, depth + 1)
            }
        }

        visit(root, 0)
        return ScreenSnapshot(packageName = pkg, elements = results)
    }

    private fun collectDirectDescendantLabel(parent: AccessibilityNodeInfo, maxDepth: Int = 2): String {
        val parts = mutableListOf<String>()
        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > maxDepth || parts.size >= 3) return
            val t = node.text?.toString()?.trim().orEmpty()
            val d = node.contentDescription?.toString()?.trim().orEmpty()
            val chosen = t.ifEmpty { d }
            if (chosen.isNotEmpty()) {
                parts.add(chosen)
            }
            for (i in 0 until node.childCount) {
                walk(node.getChild(i), depth + 1)
            }
        }
        walk(parent, 0)
        return parts.distinct().joinToString(" · ")
    }

    suspend fun runCursorDemo() {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        showOverlayStatus("AI कर्सर परीक्षण सक्रिय…")
        cursorOverlay?.animateMoveAndClick(w * 0.25f, h * 0.35f, "कर्सर सक्रिय है!")
        kotlinx.coroutines.delay(220L)
        cursorOverlay?.animateMoveAndClick(w * 0.72f, h * 0.52f, "AI कर्सर तैयार है!")
        scheduleOverlayHide(1_400L)
    }

    private fun selectBestApplicationRoot(): AccessibilityNodeInfo? {
        val active = rootInActiveWindow
        val activePkg = active?.packageName?.toString().orEmpty()
        if (active != null && activePkg.isNotBlank() && activePkg != packageName && activePkg != "com.android.systemui") {
            return active
        }
        val appWindowRoot = runCatching {
            windows.firstOrNull { win ->
                val root = win.root
                val pkg = root?.packageName?.toString().orEmpty()
                win.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION &&
                    root != null &&
                    pkg.isNotBlank() &&
                    pkg != packageName
            }?.root
        }.getOrNull()
        return appWindowRoot ?: active
    }

    suspend fun waitForTargetAppWindow(avoidPackage: String, maxWaitMs: Long = 3_200L): ScreenSnapshot {
        val deadline = System.currentTimeMillis() + maxWaitMs
        var latest = readScreenSnapshot()
        while (System.currentTimeMillis() < deadline) {
            if (latest.packageName.isNotBlank() &&
                latest.packageName != avoidPackage &&
                latest.elements.isNotEmpty()
            ) {
                return latest
            }
            kotlinx.coroutines.delay(350L)
            latest = readScreenSnapshot()
        }
        return latest
    }

    suspend fun clickElement(element: UiNodeSummary, statusText: String): Boolean {
        val x = element.centerX.coerceIn(8f, resources.displayMetrics.widthPixels - 8f)
        val y = element.centerY.coerceIn(8f, resources.displayMetrics.heightPixels - 8f)
        cursorOverlay?.animateMoveAndClick(x, y, statusText)
        val gestured = dispatchTapGesture(x, y)
        if (gestured) return true

        // Fallback to AccessibilityNodeInfo ACTION_CLICK
        val matchingNode = findMatchingNodeByBounds(element.bounds, element.label)
        return matchingNode?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    suspend fun clickCoordinates(x: Float, y: Float, statusText: String): Boolean {
        val clampedX = x.coerceIn(8f, resources.displayMetrics.widthPixels - 8f)
        val clampedY = y.coerceIn(8f, resources.displayMetrics.heightPixels - 8f)
        cursorOverlay?.animateMoveAndClick(clampedX, clampedY, statusText)
        return dispatchTapGesture(clampedX, clampedY)
    }

    suspend fun typeIntoElement(
        element: UiNodeSummary,
        text: String,
        submitSearch: Boolean,
        statusText: String
    ): Pair<Boolean, Boolean> {
        val x = element.centerX.coerceIn(8f, resources.displayMetrics.widthPixels - 8f)
        val y = element.centerY.coerceIn(8f, resources.displayMetrics.heightPixels - 8f)
        cursorOverlay?.animateMoveAndClick(x, y, statusText)
        dispatchTapGesture(x, y)

        // Allow browsers/apps (like Chrome omnibox) to expand from placeholder into a focused EditText
        kotlinx.coroutines.delay(450L)

        val activeRoot = selectBestApplicationRoot() ?: rootInActiveWindow
        val matched = findMatchingNodeByBounds(element.bounds, element.label)?.takeIf { it.isEditable }
        val focusedInput = activeRoot?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
        val node = focusedInput ?: matched ?: findFirstEditableNode(activeRoot)
            ?: return (false to false)

        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val setOk = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        var submitted = false
        if (setOk && submitSearch) {
            kotlinx.coroutines.delay(220L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                submitted = node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }
        }
        return (setOk to submitted)
    }

    suspend fun scrollScreen(down: Boolean, statusText: String): Boolean {
        val dm = resources.displayMetrics
        val x = dm.widthPixels * 0.5f
        val startY = if (down) dm.heightPixels * 0.72f else dm.heightPixels * 0.30f
        val endY = if (down) dm.heightPixels * 0.28f else dm.heightPixels * 0.72f

        cursorOverlay?.animateMoveTo(x, startY, statusText, durationMs = 240L)
        cursorOverlay?.animateMoveTo(x, endY, statusText, durationMs = 360L)
        return dispatchSwipeGesture(x, startY, x, endY, durationMs = 340L)
    }

    fun performGlobalNavigation(action: Int, statusText: String): Boolean {
        cursorOverlay?.updateStatus(statusText)
        return performGlobalAction(action)
    }

    private fun findMatchingNodeByBounds(targetBounds: Rect, targetLabel: String): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        fun search(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null) return null
            val r = Rect()
            node.getBoundsInScreen(r)
            if (r == targetBounds) return node
            for (i in 0 until node.childCount) {
                val found = search(node.getChild(i))
                if (found != null) return found
            }
            return null
        }
        search(root)?.let { return it }

        if (targetLabel.isNotBlank()) {
            return root.findAccessibilityNodeInfosByText(targetLabel)?.firstOrNull()
        }
        return null
    }

    private fun findFirstEditableNode(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (root == null) return null
        if (root.isEditable && root.isVisibleToUser) return root
        for (i in 0 until root.childCount) {
            val found = findFirstEditableNode(root.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private suspend fun dispatchTapGesture(x: Float, y: Float): Boolean =
        suspendCancellableCoroutine { cont ->
            val path = Path().apply { moveTo(x, y) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val dispatched = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null
            )
            if (!dispatched && cont.isActive) {
                cont.resume(false)
            }
        }

    private suspend fun dispatchSwipeGesture(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long
    ): Boolean = suspendCancellableCoroutine { cont ->
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
            },
            null
        )
        if (!dispatched && cont.isActive) {
            cont.resume(false)
        }
    }

    companion object {
        private const val TAG = "NivaAccessibility"
        private const val MAX_NODES = 90

        @Volatile
        var activeService: NivaAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _currentPackage = MutableStateFlow("")
        val currentPackage: StateFlow<String> = _currentPackage.asStateFlow()

        private val _stopRequestedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
        val stopRequestedEvents: SharedFlow<Unit> = _stopRequestedEvents.asSharedFlow()
    }
}
