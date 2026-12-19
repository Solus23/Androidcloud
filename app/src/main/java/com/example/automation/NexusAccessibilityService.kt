package com.example.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AccessibilityAuditSummary(
    val packageName: String,
    val totalNodes: Int,
    val interactiveNodes: Int,
    val textFieldNodes: Int,
    val missingContentDescriptions: Int,
    val offscreenOrClippedNodes: Int,
    val sampleLabels: List<String>
) {
    fun toSummaryString(): String =
        "pkg=$packageName, nodes=$totalNodes, interactive=$interactiveNodes, missingDesc=$missingContentDescriptions, clipped=$offscreenOrClippedNodes"
}

/**
 * Target-scoped AccessibilityService strictly limited to the user-approved test package.
 * Never reads or automates unrelated apps, banking screens, or system settings.
 */
class NexusAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Strictly ignore all events unless an approved target package is active
        val approved = _activeTargetPackage.value ?: return
        if (event?.packageName?.toString() != approved) return
        _lastApprovedPackageSeen.value = approved
        val type = event.eventType
        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            lastUiChangeEpochMs = System.currentTimeMillis()
        }
    }

    override fun onInterrupt() {
        // Clear target immediately on system interruption
        clearApprovedTarget()
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        _isConnected.value = false
        clearApprovedTarget()
    }

    private fun getApprovedRoot(): AccessibilityNodeInfo? {
        val approved = _activeTargetPackage.value ?: return null
        val root = rootInActiveWindow ?: return null
        return if (root.packageName?.toString() == approved) root else null
    }

    fun inspectCurrentHierarchy(): AccessibilityAuditSummary? {
        val approved = _activeTargetPackage.value ?: return null
        val root = getApprovedRoot() ?: return null
        val display = resources.displayMetrics
        var total = 0
        var interactive = 0
        var textFields = 0
        var missingDesc = 0
        var clipped = 0
        val labels = mutableListOf<String>()

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 24 || total > 350) return
            total++
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            val isInteractive = node.isClickable || node.isLongClickable || node.isCheckable
            if (isInteractive) interactive++
            if (node.isEditable) textFields++

            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            if (text.isNotEmpty() && labels.size < 12) labels.add(text.take(40))
            else if (desc.isNotEmpty() && labels.size < 12) labels.add(desc.take(40))

            if (isInteractive && text.isEmpty() && desc.isEmpty()) missingDesc++
            if (bounds.width() > 0 && bounds.height() > 0) {
                if (bounds.right > display.widthPixels + 8 || bounds.bottom > display.heightPixels + 8) {
                    clipped++
                }
            }
            for (i in 0 until node.childCount) {
                walk(node.getChild(i), depth + 1)
            }
        }

        walk(root, 0)
        return AccessibilityAuditSummary(
            packageName = approved,
            totalNodes = total,
            interactiveNodes = interactive,
            textFieldNodes = textFields,
            missingContentDescriptions = missingDesc,
            offscreenOrClippedNodes = clipped,
            sampleLabels = labels
        )
    }

    fun findTextOrDesc(query: String): Boolean {
        val root = getApprovedRoot() ?: return false
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return false
        val matches = root.findAccessibilityNodeInfosByText(query)
        if (!matches.isNullOrEmpty()) return true
        return searchRecursively(root) { node ->
            node.contentDescription?.toString()?.lowercase()?.contains(needle) == true ||
                node.viewIdResourceName?.lowercase()?.contains(needle) == true
        } != null
    }

    fun tapElementByDescription(target: String): Result<String> {
        val root = getApprovedRoot()
            ?: return Result.failure(IllegalStateException("Approved target app is not currently in the foreground"))
        val needle = target.trim()
        val match = root.findAccessibilityNodeInfosByText(needle).firstOrNull()
            ?: searchRecursively(root) { node ->
                node.contentDescription?.toString()?.contains(needle, ignoreCase = true) == true ||
                    node.viewIdResourceName?.contains(needle, ignoreCase = true) == true
            }
            ?: return Result.failure(NoSuchElementException("Element matching '$needle' not found in accessible tree"))

        if (match.isClickable && match.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return Result.success("Tapped '$needle' via ACTION_CLICK")
        }
        val parent = match.parent
        if (parent != null && parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return Result.success("Tapped parent of '$needle'")
        }
        // Fallback: dispatch tap gesture at center bounds
        val rect = Rect()
        match.getBoundsInScreen(rect)
        if (rect.width() > 0 && rect.height() > 0) {
            return tapPoint(rect.exactCenterX(), rect.exactCenterY())
        }
        return Result.failure(IllegalStateException("Element '$needle' is not clickable"))
    }

    fun tapPoint(x: Float, y: Float): Result<String> {
        if (_activeTargetPackage.value == null) {
            return Result.failure(IllegalStateException("No approved target session active"))
        }
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 90L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = dispatchGesture(gesture, null, null)
        return if (dispatched) {
            Result.success("Dispatched tap gesture at (${x.toInt()}, ${y.toInt()})")
        } else {
            Result.failure(IllegalStateException("System rejected tap gesture"))
        }
    }

    fun scroll(direction: String): Result<String> {
        val root = getApprovedRoot()
            ?: return Result.failure(IllegalStateException("Approved target app is not in the foreground"))
        val backward = direction.equals("UP", ignoreCase = true) || direction.equals("BACKWARD", ignoreCase = true)
        val scrollable = searchRecursively(root) { it.isScrollable }
        if (scrollable != null) {
            val action = if (backward) {
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            } else {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            }
            if (scrollable.performAction(action)) {
                return Result.success("Scrolled ${if (backward) "UP" else "DOWN"} on scrollable container")
            }
        }
        // Gesture fallback
        val dm = resources.displayMetrics
        val cx = dm.widthPixels * 0.5f
        val startY = if (backward) dm.heightPixels * 0.35f else dm.heightPixels * 0.72f
        val endY = if (backward) dm.heightPixels * 0.72f else dm.heightPixels * 0.32f
        val path = Path().apply {
            moveTo(cx, startY)
            lineTo(cx, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 320L))
            .build()
        return if (dispatchGesture(gesture, null, null)) {
            Result.success("Swiped ${if (backward) "UP" else "DOWN"} via gesture")
        } else {
            Result.failure(IllegalStateException("Scroll gesture could not be dispatched"))
        }
    }

    fun inputText(targetDescription: String, text: String): Result<String> {
        val root = getApprovedRoot()
            ?: return Result.failure(IllegalStateException("Approved target app is not in the foreground"))
        val needle = targetDescription.trim()
        val editable = (if (needle.isNotEmpty()) {
            root.findAccessibilityNodeInfosByText(needle).firstOrNull { it.isEditable }
        } else null) ?: searchRecursively(root) { node ->
            node.isEditable && (needle.isEmpty() ||
                node.hintText?.toString()?.contains(needle, ignoreCase = true) == true ||
                node.contentDescription?.toString()?.contains(needle, ignoreCase = true) == true ||
                node.viewIdResourceName?.contains(needle, ignoreCase = true) == true)
        } ?: searchRecursively(root) { it.isEditable }
            ?: return Result.failure(NoSuchElementException("No editable text field found for '$needle'"))

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return if (editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            Result.success("Entered test text (${text.length} chars)")
        } else {
            Result.failure(IllegalStateException("Target text field rejected ACTION_SET_TEXT"))
        }
    }

    fun navigateBack(): Boolean {
        if (_activeTargetPackage.value == null) return false
        return performGlobalAction(GLOBAL_ACTION_BACK)
    }

    private fun searchRecursively(
        node: AccessibilityNodeInfo?,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (node == null) return null
        if (predicate(node)) return node
        for (i in 0 until node.childCount) {
            val found = searchRecursively(node.getChild(i), predicate)
            if (found != null) return found
        }
        return null
    }

    suspend fun awaitUiSettled(quietWindowMs: Long = 500L, maxWaitMs: Long = 3500L): Boolean {
        val start = System.currentTimeMillis()
        lastUiChangeEpochMs = start
        while (System.currentTimeMillis() - start < maxWaitMs) {
            val quietFor = System.currentTimeMillis() - lastUiChangeEpochMs
            if (quietFor >= quietWindowMs) return true
            delay(100L)
        }
        return false
    }

    companion object {
        @Volatile
        var instance: NexusAccessibilityService? = null
            private set

        @Volatile
        private var lastUiChangeEpochMs: Long = 0L

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _activeTargetPackage = MutableStateFlow<String?>(null)
        val activeTargetPackage: StateFlow<String?> = _activeTargetPackage.asStateFlow()

        private val _lastApprovedPackageSeen = MutableStateFlow<String?>(null)
        val lastApprovedPackageSeen: StateFlow<String?> = _lastApprovedPackageSeen.asStateFlow()

        fun setApprovedTarget(packageName: String) {
            _activeTargetPackage.value = packageName.trim().takeIf { it.isNotEmpty() }
            lastUiChangeEpochMs = System.currentTimeMillis()
        }

        fun clearApprovedTarget() {
            _activeTargetPackage.value = null
        }
    }
}
