package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.util.Log
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.math.hypot

/**
 * Executes accessibility actions on nodes and the screen.
 *
 * Provides four categories of actions:
 * 1. **Node actions**: Click, long-click, set text, scroll on specific accessibility nodes.
 * 2. **Coordinate-based actions**: Tap, long press, double tap, swipe, scroll at screen coordinates.
 * 3. **Global actions**: Back, home, recents, notifications, quick settings.
 * 4. **Advanced gestures**: Pinch, custom multi-path gestures.
 *
 * Accesses [McpAccessibilityService.instance] directly (singleton pattern) because the
 * accessibility service is system-managed and cannot be injected via Hilt.
 *
 * Uses [AccessibilityNodeCache] for O(1) node resolution on cache hits (populated during
 * tree parsing). Falls back to [walkAndMatch] tree traversal on cache miss/stale/identity
 * mismatch. Uses [AccessibilityTreeParser.generateNodeId] to re-verify node identity after
 * [AccessibilityNodeInfo.refresh].
 *
 * This class is Hilt-injectable.
 */
@Suppress("TooManyFunctions", "LargeClass")
class ActionExecutorImpl
    @Inject
    constructor(
        private val nodeCache: AccessibilityNodeCache,
        private val treeParser: AccessibilityTreeParser,
    ) : ActionExecutor {
        // ─────────────────────────────────────────────────────────────────────────
        // Node Actions
        // ─────────────────────────────────────────────────────────────────────────

        /**
         * Clicks the node identified by [nodeId] in the parsed [tree].
         *
         * Finds the corresponding real [AccessibilityNodeInfo] and performs ACTION_CLICK.
         *
         * @return [Result.success] if the action was performed, [Result.failure] otherwise.
         */
        override suspend fun clickNode(
            nodeId: String,
            windows: List<WindowData>,
        ): Result<Unit> {
            return performNodeAction(nodeId, windows, "click") { realNode ->
                if (!realNode.isClickable) {
                    return@performNodeAction Result.failure(
                        IllegalStateException("Node '$nodeId' is not clickable"),
                    )
                }
                val success = realNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                if (success) {
                    Result.success(Unit)
                } else {
                    Result.failure(
                        RuntimeException("ACTION_CLICK failed on node '$nodeId'"),
                    )
                }
            }
        }

        /**
         * Long-clicks the node identified by [nodeId] in the parsed [tree].
         */
        override suspend fun longClickNode(
            nodeId: String,
            windows: List<WindowData>,
        ): Result<Unit> {
            return performNodeAction(nodeId, windows, "long click") { realNode ->
                if (!realNode.isLongClickable) {
                    return@performNodeAction Result.failure(
                        IllegalStateException("Node '$nodeId' is not long-clickable"),
                    )
                }
                val success = realNode.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
                if (success) {
                    Result.success(Unit)
                } else {
                    Result.failure(
                        RuntimeException("ACTION_LONG_CLICK failed on node '$nodeId'"),
                    )
                }
            }
        }

        /**
         * Performs the first action of the live node [nodeId] listed with [label] ([NodeActionLabels.actionFor]).
         * Both failures are [IllegalStateException]s whose messages leave the label out.
         */
        override suspend fun performLabelledAction(
            nodeId: String,
            windows: List<WindowData>,
            label: String,
        ): Result<Unit> =
            performNodeAction(nodeId, windows, "labelled action") { realNode ->
                val action =
                    NodeActionLabels.actionFor(realNode, label)
                        ?: return@performNodeAction Result.failure(
                            IllegalStateException(
                                "Node '$nodeId' no longer offers the requested action; read the screen again",
                            ),
                        )
                if (realNode.performAction(action.id)) {
                    Result.success(Unit)
                } else {
                    Result.failure(IllegalStateException("Action failed on node '$nodeId'"))
                }
            }

        /**
         * Gives input focus to the node identified by [nodeId] (ACTION_FOCUS). A click does not always move input
         * focus: in Chrome, clicking a web input through accessibility can leave it on the previously focused input.
         */
        override suspend fun focusNode(
            nodeId: String,
            windows: List<WindowData>,
        ): Result<Unit> =
            performNodeAction(nodeId, windows, "focus") { realNode ->
                if (!realNode.isFocusable) {
                    return@performNodeAction Result.failure(
                        IllegalStateException("Node '$nodeId' is not focusable"),
                    )
                }
                if (realNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) {
                    Result.success(Unit)
                } else {
                    Result.failure(RuntimeException("ACTION_FOCUS failed on node '$nodeId'"))
                }
            }

        /**
         * Sets [text] on the editable node identified by [nodeId] in the parsed [tree].
         */
        override suspend fun setTextOnNode(
            nodeId: String,
            text: String,
            windows: List<WindowData>,
        ): Result<Unit> {
            return performNodeAction(nodeId, windows, "set text") { realNode ->
                if (!realNode.isEditable) {
                    return@performNodeAction Result.failure(
                        IllegalStateException("Node '$nodeId' is not editable"),
                    )
                }
                val arguments =
                    Bundle().apply {
                        putCharSequence(
                            AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                            text,
                        )
                    }
                val success =
                    realNode.performAction(
                        AccessibilityNodeInfo.ACTION_SET_TEXT,
                        arguments,
                    )
                if (success) {
                    Result.success(Unit)
                } else {
                    Result.failure(
                        RuntimeException("ACTION_SET_TEXT failed on node '$nodeId'"),
                    )
                }
            }
        }

        /**
         * Scrolls the node identified by [nodeId] in the given [direction].
         */
        override suspend fun scrollNode(
            nodeId: String,
            direction: ScrollDirection,
            windows: List<WindowData>,
        ): Result<Unit> {
            return performNodeAction(nodeId, windows, "scroll") { realNode ->
                if (!realNode.isScrollable) {
                    return@performNodeAction Result.failure(
                        IllegalStateException("Node '$nodeId' is not scrollable"),
                    )
                }
                val action =
                    when (direction) {
                        ScrollDirection.UP, ScrollDirection.LEFT -> {
                            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                        }

                        ScrollDirection.DOWN, ScrollDirection.RIGHT -> {
                            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                        }
                    }
                val success = realNode.performAction(action)
                if (success) {
                    Result.success(Unit)
                } else {
                    Result.failure(
                        RuntimeException("Scroll ${direction.name} failed on node '$nodeId'"),
                    )
                }
            }
        }

        // ─────────────────────────────────────────────────────────────────────────
        // Coordinate-Based Actions
        // ─────────────────────────────────────────────────────────────────────────

        /**
         * Performs a single tap at the specified coordinates.
         */
        override suspend fun tap(
            x: Float,
            y: Float,
        ): Result<Unit> {
            validateCoordinates(x, y)?.let { return it }
            val path = Path().apply { moveTo(x, y) }
            val stroke =
                GestureDescription.StrokeDescription(
                    path,
                    0L,
                    TAP_DURATION_MS,
                )
            return dispatchSingleStrokeGesture(stroke, "tap($x, $y)")
        }

        /**
         * Performs a long press at the specified coordinates.
         *
         * @param duration Press duration in milliseconds.
         *     Defaults to [ActionExecutor.DEFAULT_LONG_PRESS_DURATION_MS].
         */
        override suspend fun longPress(
            x: Float,
            y: Float,
            duration: Long,
        ): Result<Unit> {
            validateCoordinates(x, y)?.let { return it }
            val path = Path().apply { moveTo(x, y) }
            val stroke =
                GestureDescription.StrokeDescription(
                    path,
                    0L,
                    duration,
                )
            return dispatchSingleStrokeGesture(stroke, "longPress($x, $y, ${duration}ms)")
        }

        /**
         * Performs a double tap at the specified coordinates.
         *
         * Dispatches two separate single-tap gestures sequentially with a small delay
         * between them. Using two separate gesture dispatches (rather than two strokes
         * in a single GestureDescription) avoids Android's multi-touch interpretation
         * and ensures the system recognizes the double-tap pattern reliably.
         */
        @Suppress("ReturnCount")
        override suspend fun doubleTap(
            x: Float,
            y: Float,
        ): Result<Unit> {
            validateCoordinates(x, y)?.let { return it }

            val firstResult = tap(x, y)
            if (firstResult.isFailure) {
                return firstResult
            }

            delay(DOUBLE_TAP_GAP_MS)

            return tap(x, y)
        }

        /**
         * Performs a swipe gesture from (x1, y1) to (x2, y2).
         *
         * @param duration Swipe duration in milliseconds.
         *     Defaults to [ActionExecutor.DEFAULT_SWIPE_DURATION_MS].
         */
        @Suppress("ReturnCount")
        override suspend fun swipe(
            x1: Float,
            y1: Float,
            x2: Float,
            y2: Float,
            duration: Long,
        ): Result<Unit> {
            validateCoordinates(x1, y1)?.let { return it }
            validateCoordinates(x2, y2)?.let { return it }
            val path =
                Path().apply {
                    moveTo(x1, y1)
                    lineTo(x2, y2)
                }
            val stroke =
                GestureDescription.StrokeDescription(
                    path,
                    0L,
                    duration,
                )
            return dispatchSingleStrokeGesture(
                stroke,
                "swipe($x1,$y1 -> $x2,$y2, ${duration}ms)",
            )
        }

        /**
         * Scrolls the screen in the given [direction] by the given [amount].
         *
         * Calculates start and end coordinates as percentages of the screen size
         * and dispatches a swipe gesture. The swipe direction is the **opposite**
         * of the scroll direction because the finger must move against the desired
         * scroll direction (e.g., to "scroll down" and reveal content below, the
         * finger swipes upward).
         *
         * When [variancePercent] > 0, three independent random offsets are applied:
         * 1. **Center X**: shifted by ±[variancePercent] of screen width
         * 2. **Center Y**: shifted by ±[variancePercent] of screen height
         * 3. **Scroll distance**: adjusted by ±[variancePercent] of the relevant dimension
         *
         * All final coordinates are clamped to [0, screenDimension] to prevent
         * off-screen gestures.
         */
        @Suppress("ReturnCount")
        override suspend fun scroll(
            direction: ScrollDirection,
            amount: ScrollAmount,
            variancePercent: Float,
        ): Result<Unit> {
            require(variancePercent in 0f..ActionExecutor.MAX_SCROLL_VARIANCE_PERCENT) {
                "variancePercent must be between 0 and ${ActionExecutor.MAX_SCROLL_VARIANCE_PERCENT}, " +
                    "got: $variancePercent"
            }

            val service =
                McpAccessibilityService.instance
                    ?: return Result.failure(
                        IllegalStateException("Accessibility service is not available"),
                    )

            val screenInfo = service.getScreenInfo()
            val screenWidth = screenInfo.width.toFloat()
            val screenHeight = screenInfo.height.toFloat()

            val centerX = applyVariance(screenWidth / 2f, screenWidth, variancePercent)
            val centerY = applyVariance(screenHeight / 2f, screenHeight, variancePercent)

            val baseDimension =
                when (direction) {
                    ScrollDirection.UP, ScrollDirection.DOWN -> screenHeight
                    ScrollDirection.LEFT, ScrollDirection.RIGHT -> screenWidth
                }
            val scrollDistance =
                (
                    baseDimension * amount.screenPercentage +
                        baseDimension * variancePercent * randomSignedOffset()
                ).coerceAtLeast(MIN_SCROLL_DISTANCE)

            return dispatchScrollSwipe(direction, centerX, centerY, scrollDistance, screenInfo)
        }

        /**
         * Dispatches the swipe gesture for the given scroll [direction].
         *
         * Each direction computes start/end coordinates from the center and
         * [scrollDistance], clamps them to screen bounds, and enforces a minimum
         * separation of [MIN_SCROLL_DISTANCE] to prevent zero-length gestures.
         */
        private suspend fun dispatchScrollSwipe(
            direction: ScrollDirection,
            centerX: Float,
            centerY: Float,
            scrollDistance: Float,
            screenInfo: ScreenInfo,
        ): Result<Unit> {
            val screenWidth = screenInfo.width.toFloat()
            val screenHeight = screenInfo.height.toFloat()
            val halfDistance = scrollDistance / 2f
            return when (direction) {
                // Scroll up (reveal content above): finger swipes downward (y1 < y2)
                ScrollDirection.UP -> {
                    val startY = (centerY - halfDistance).coerceIn(0f, screenHeight)
                    val endY = (centerY + halfDistance).coerceIn(0f, screenHeight)
                    val adjustedStartY =
                        startY.coerceAtMost(endY - MIN_SCROLL_DISTANCE).coerceIn(0f, screenHeight)
                    swipe(centerX, adjustedStartY, centerX, endY)
                }

                // Scroll down (reveal content below): finger swipes upward (y1 > y2)
                ScrollDirection.DOWN -> {
                    val startY = (centerY + halfDistance).coerceIn(0f, screenHeight)
                    val endY = (centerY - halfDistance).coerceIn(0f, screenHeight)
                    val adjustedStartY =
                        startY.coerceAtLeast(endY + MIN_SCROLL_DISTANCE).coerceIn(0f, screenHeight)
                    swipe(centerX, adjustedStartY, centerX, endY)
                }

                // Scroll left (reveal content to the left): finger swipes rightward (x1 < x2)
                ScrollDirection.LEFT -> {
                    val startX = (centerX - halfDistance).coerceIn(0f, screenWidth)
                    val endX = (centerX + halfDistance).coerceIn(0f, screenWidth)
                    val adjustedStartX =
                        startX.coerceAtMost(endX - MIN_SCROLL_DISTANCE).coerceIn(0f, screenWidth)
                    swipe(adjustedStartX, centerY, endX, centerY)
                }

                // Scroll right (reveal content to the right): finger swipes leftward (x1 > x2)
                ScrollDirection.RIGHT -> {
                    val startX = (centerX + halfDistance).coerceIn(0f, screenWidth)
                    val endX = (centerX - halfDistance).coerceIn(0f, screenWidth)
                    val adjustedStartX =
                        startX.coerceAtLeast(endX + MIN_SCROLL_DISTANCE).coerceIn(0f, screenWidth)
                    swipe(adjustedStartX, centerY, endX, centerY)
                }
            }
        }

        /**
         * Drags from (fromX, fromY) to (toX, toY), then holds still before lifting: the held end stops the content
         * where the finger stopped, while a drag lifted in motion lets it glide on. Both strokes run non-cancellable,
         * as a cancellation between them would leave the injected pointer down; that is bounded by the strokes plus
         * one [GESTURE_TIMEOUT_MS] per stroke.
         */
        override suspend fun dragAndHold(
            fromX: Float,
            fromY: Float,
            toX: Float,
            toY: Float,
        ): Result<Unit> {
            val service = dragService(fromX, fromY, toX, toY).getOrElse { return Result.failure(it) }
            val description = "dragAndHold($fromX,$fromY -> $toX,$toY)"
            return withContext(NonCancellable) {
                val move =
                    GestureDescription.StrokeDescription(
                        Path().apply {
                            moveTo(fromX, fromY)
                            lineTo(toX, toY)
                        },
                        0L,
                        ActionExecutor.DRAG_MOVE_MS,
                        true,
                    )
                val moved = dispatchGesture(service, GestureDescription.Builder().addStroke(move).build(), description)
                if (moved.isFailure) {
                    moved
                } else {
                    val hold =
                        move.continueStroke(
                            Path().apply { moveTo(toX, toY) },
                            0L,
                            ActionExecutor.DRAG_HOLD_MS,
                            false,
                        )
                    dispatchGesture(service, GestureDescription.Builder().addStroke(hold).build(), "$description hold")
                }
            }
        }

        /**
         * The service to drag with, or why nothing may be dispatched: invalid coordinates, no service, or a drag
         * shorter than [MIN_DRAG_TOUCH_SLOPS] touch slops, which would not scroll and whose held end would make it a
         * long press.
         */
        private fun dragService(
            fromX: Float,
            fromY: Float,
            toX: Float,
            toY: Float,
        ): Result<McpAccessibilityService> {
            val invalid = (validateCoordinates(fromX, fromY) ?: validateCoordinates(toX, toY))?.exceptionOrNull()
            val service = McpAccessibilityService.instance
            val length = hypot(toX - fromX, toY - fromY)
            return when {
                invalid != null -> {
                    Result.failure(invalid)
                }

                service == null -> {
                    Result.failure(IllegalStateException("Accessibility service is not available"))
                }

                length < MIN_DRAG_TOUCH_SLOPS * ViewConfiguration.get(service).scaledTouchSlop -> {
                    Result.failure(IllegalArgumentException("Drag of ${length}px is too short to scroll"))
                }

                else -> {
                    Result.success(service)
                }
            }
        }

        /**
         * Applies random variance to a [base] value within [0, maxBound].
         */
        private fun applyVariance(
            base: Float,
            maxBound: Float,
            variancePercent: Float,
        ): Float = (base + maxBound * variancePercent * randomSignedOffset()).coerceIn(0f, maxBound)

        /**
         * Returns a random Float in [-1.0, 1.0) for use as a signed variance offset.
         */
        private fun randomSignedOffset(): Float =
            (kotlin.random.Random.nextFloat() * 2f) -
                1f

        // ─────────────────────────────────────────────────────────────────────────
        // Global Actions
        // ─────────────────────────────────────────────────────────────────────────

        /**
         * Presses the Back button.
         */
        override suspend fun pressBack(): Result<Unit> =
            performGlobalAction(
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK,
                "pressBack",
            )

        /**
         * Presses the Home button.
         */
        override suspend fun pressHome(): Result<Unit> =
            performGlobalAction(
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME,
                "pressHome",
            )

        /**
         * Opens the Recents screen.
         */
        override suspend fun pressRecents(): Result<Unit> =
            performGlobalAction(
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS,
                "pressRecents",
            )

        /**
         * Opens the notification shade.
         */
        override suspend fun openNotifications(): Result<Unit> =
            performGlobalAction(
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS,
                "openNotifications",
            )

        /**
         * Opens the quick settings panel.
         */
        override suspend fun openQuickSettings(): Result<Unit> =
            performGlobalAction(
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS,
                "openQuickSettings",
            )

        /**
         * Locks the screen.
         */
        override suspend fun lockScreen(): Result<Unit> =
            performGlobalAction(
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN,
                "lockScreen",
            )

        /**
         * Dismisses the soft keyboard if an input-method window is currently shown.
         *
         * Detects the keyboard via [McpAccessibilityService.getAccessibilityWindows] (an
         * INPUT_METHOD-type window exists only while the IME is visible) and, if present, sends
         * GLOBAL_ACTION_BACK — which the system routes to closing the IME first. When no keyboard
         * is open it returns `false` without performing any action; BACK is dispatched only when
         * an IME window was detected, so it is not used to navigate back.
         */
        override suspend fun dismissKeyboard(): Result<Boolean> {
            val service =
                McpAccessibilityService.instance
                    ?: return Result.failure(
                        IllegalStateException("Accessibility service is not available"),
                    )

            val windows = service.getAccessibilityWindows()
            val keyboardOpen =
                try {
                    windows.any {
                        it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD
                    }
                } finally {
                    // Recycle all AccessibilityWindowInfo objects for consistency
                    for (w in windows) {
                        @Suppress("DEPRECATION")
                        w.recycle()
                    }
                }

            return when {
                !keyboardOpen -> {
                    Log.d(TAG, "dismissKeyboard: no input-method window open, nothing to dismiss")
                    Result.success(false)
                }

                // A keyboard was detected just above, so BACK closes the IME rather than navigating
                // back. Reuse the shared helper for uniform success/failure logging, mapping its
                // Unit success to `true`.
                else -> {
                    performGlobalAction(
                        android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK,
                        "dismissKeyboard",
                    ).map { true }
                }
            }
        }

        // ─────────────────────────────────────────────────────────────────────────
        // Advanced Gestures
        // ─────────────────────────────────────────────────────────────────────────

        /**
         * Performs a pinch gesture centered at ([centerX], [centerY]).
         *
         * @param scale Scale factor. > 1 = zoom in (fingers move apart), < 1 = zoom out (fingers come together).
         * @param duration Gesture duration in milliseconds.
         */
        @Suppress("ReturnCount")
        override suspend fun pinch(
            centerX: Float,
            centerY: Float,
            scale: Float,
            duration: Long,
        ): Result<Unit> {
            require(scale > 0f) { "Scale must be positive, got $scale" }

            if (scale == 1.0f) {
                Log.w(TAG, "pinch() called with scale=1.0 (no-op), returning success")
                return Result.success(Unit)
            }

            validateCoordinates(centerX, centerY)?.let { return it }

            val service =
                McpAccessibilityService.instance
                    ?: return Result.failure(
                        IllegalStateException("Accessibility service is not available"),
                    )

            val screenInfo = service.getScreenInfo()
            val screenWidth = screenInfo.width.toFloat()
            val screenHeight = screenInfo.height.toFloat()

            val startDistance = PINCH_BASE_DISTANCE
            val endDistance = PINCH_BASE_DISTANCE * scale

            val finger1StartX = (centerX - startDistance).coerceIn(0f, screenWidth)
            val finger1EndX = (centerX - endDistance).coerceIn(0f, screenWidth)
            val finger2StartX = (centerX + startDistance).coerceIn(0f, screenWidth)
            val finger2EndX = (centerX + endDistance).coerceIn(0f, screenWidth)
            val clampedCenterY = centerY.coerceIn(0f, screenHeight)

            val finger1Path =
                Path().apply {
                    moveTo(finger1StartX, clampedCenterY)
                    lineTo(finger1EndX, clampedCenterY)
                }
            val finger2Path =
                Path().apply {
                    moveTo(finger2StartX, clampedCenterY)
                    lineTo(finger2EndX, clampedCenterY)
                }

            val stroke1 = GestureDescription.StrokeDescription(finger1Path, 0L, duration)
            val stroke2 = GestureDescription.StrokeDescription(finger2Path, 0L, duration)

            val gesture =
                GestureDescription
                    .Builder()
                    .addStroke(stroke1)
                    .addStroke(stroke2)
                    .build()

            return dispatchGesture(
                service,
                gesture,
                "pinch($centerX, $centerY, scale=$scale, ${duration}ms)",
            )
        }

        /**
         * Executes a custom multi-path gesture.
         *
         * @param paths A list of paths, where each path is a list of [GesturePoint]s.
         *              Each path represents one finger's movement.
         */
        @Suppress("ReturnCount")
        override suspend fun customGesture(paths: List<List<GesturePoint>>): Result<Unit> {
            if (paths.isEmpty()) {
                return Result.failure(IllegalArgumentException("Gesture paths must not be empty"))
            }

            val service =
                McpAccessibilityService.instance
                    ?: return Result.failure(
                        IllegalStateException("Accessibility service is not available"),
                    )

            val builder = GestureDescription.Builder()

            for ((pathIndex, points) in paths.withIndex()) {
                if (points.size < 2) {
                    return Result.failure(
                        IllegalArgumentException(
                            "Path $pathIndex must have at least 2 points, has ${points.size}",
                        ),
                    )
                }

                for (point in points) {
                    validateCoordinates(point.x, point.y)?.let { return it }
                }

                val path =
                    Path().apply {
                        moveTo(points[0].x, points[0].y)
                        for (i in 1 until points.size) {
                            lineTo(points[i].x, points[i].y)
                        }
                    }

                val startTime = points[0].time
                val endTime = points.last().time
                val duration = (endTime - startTime).coerceAtLeast(1L)

                val stroke = GestureDescription.StrokeDescription(path, startTime, duration)
                builder.addStroke(stroke)
            }

            return dispatchGesture(
                service,
                builder.build(),
                "customGesture(${paths.size} paths)",
            )
        }

        // ─────────────────────────────────────────────────────────────────────────
        // Node Resolution (Parsed ID -> Real AccessibilityNodeInfo)
        // ─────────────────────────────────────────────────────────────────────────

        /**
         * Walks the real [AccessibilityNodeInfo] tree in parallel with the parsed
         * [AccessibilityNodeData] tree to find the real node matching [nodeId].
         *
         * This is necessary because [AccessibilityNodeInfo.performAction] must be
         * called on the actual framework node, not on our parsed data class.
         *
         * @param rootNode The real root [AccessibilityNodeInfo].
         * @param nodeId The node ID to find.
         * @param tree The parsed tree (used to regenerate IDs for comparison).
         * @return The matching real [AccessibilityNodeInfo], or null if not found.
         *         The caller is responsible for recycling the returned node.
         */
        override fun findAccessibilityNodeByNodeId(
            rootNode: AccessibilityNodeInfo,
            nodeId: String,
            tree: AccessibilityNodeData,
        ): AccessibilityNodeInfo? = walkAndMatch(rootNode, tree, nodeId, recycleOnMismatch = false)

        // ─────────────────────────────────────────────────────────────────────────
        // Internal Helpers
        // ─────────────────────────────────────────────────────────────────────────

        // DESIGN NOTE — Timing gap between parse and act:
        // The caller parsed window trees at time T1 via getFreshWindows() and passes them here
        // as `windows`. This method re-queries live windows at time T2 via getAccessibilityWindows().
        // Between T1 and T2, windows can appear, disappear, or reorder. The parallel tree walk
        // (findAccessibilityNodeByNodeId) mitigates this: it matches parsed tree structure against
        // the live tree, so even if a window ID were reused by a different window, the tree
        // structure mismatch would cause "not found" rather than acting on the wrong node.
        @Suppress(
            "ReturnCount",
            "LongMethod",
            "CyclomaticComplexMethod",
            "NestedBlockDepth",
            "LoopWithTooManyJumpStatements",
        )
        private suspend fun performNodeAction(
            nodeId: String,
            windows: List<WindowData>,
            actionName: String,
            action: (AccessibilityNodeInfo) -> Result<Unit>,
        ): Result<Unit> {
            val service =
                McpAccessibilityService.instance
                    ?: return Result.failure(
                        IllegalStateException("Accessibility service is not available"),
                    )

            // Fast path: check cache for a direct hit
            val cached = nodeCache.get(nodeId)
            if (cached != null) {
                if (cached.node.refresh()) {
                    // S1 fix: re-verify node identity after refresh.
                    // refresh() updates the node's properties from the live UI.
                    // If the View was reused for a different element (e.g., RecyclerView),
                    // the regenerated nodeId will differ → treat as cache miss.
                    // NOTE: getBoundsInScreen() reads the locally cached bounds field
                    // (already updated by refresh()) — this is NOT an additional IPC call.
                    val rect = Rect()
                    cached.node.getBoundsInScreen(rect)
                    val refreshedBounds = BoundsData(rect.left, rect.top, rect.right, rect.bottom)
                    val refreshedId =
                        treeParser.generateNodeId(
                            cached.node,
                            refreshedBounds,
                            cached.depth,
                            cached.index,
                            cached.parentId,
                        )
                    if (refreshedId == nodeId) {
                        Log.d(TAG, "Cache hit for node '$nodeId', identity verified")
                        val result = action(cached.node)
                        if (result.isSuccess) {
                            Log.d(TAG, "Node action '$actionName' succeeded (cached) on '$nodeId'")
                        } else {
                            Log.w(
                                TAG,
                                "Node action '$actionName' failed (cached) on '$nodeId': " +
                                    "${result.exceptionOrNull()?.message}",
                            )
                        }
                        // Do NOT recycle cached nodes — they are owned by the cache.
                        // No try/finally needed since there is no cleanup to perform.
                        return result
                    } else {
                        Log.d(
                            TAG,
                            "Cache identity mismatch for '$nodeId' (refreshed='$refreshedId'), " +
                                "falling back to tree walk",
                        )
                    }
                } else {
                    Log.d(TAG, "Cache stale for node '$nodeId', falling back to tree walk")
                }
            } else {
                Log.d(TAG, "Cache miss for node '$nodeId', falling back to tree walk")
            }

            val realWindows = service.getAccessibilityWindows()

            // Multi-window path: match by AccessibilityWindowInfo.getId()
            if (realWindows.isNotEmpty()) {
                // Build a lookup map for O(1) window matching instead of O(n²) scanning
                val realWindowById = realWindows.associateBy { it.id }
                try {
                    for (windowData in windows) {
                        val realWindow = realWindowById[windowData.windowId] ?: continue
                        val realRootNode = realWindow.root ?: continue

                        val realNode =
                            findAccessibilityNodeByNodeId(realRootNode, nodeId, windowData.tree)
                        if (realNode != null) {
                            return try {
                                val result = action(realNode)
                                if (result.isSuccess) {
                                    Log.d(
                                        TAG,
                                        "Node action '$actionName' succeeded on node '$nodeId' " +
                                            "in window ${windowData.windowId}",
                                    )
                                } else {
                                    Log.w(
                                        TAG,
                                        "Node action '$actionName' failed on node '$nodeId': " +
                                            "${result.exceptionOrNull()?.message}",
                                    )
                                }
                                result
                            } finally {
                                // Guard against double-recycle: findAccessibilityNodeByNodeId
                                // can return the root node itself if the target is the root
                                if (realNode !== realRootNode) {
                                    @Suppress("DEPRECATION")
                                    realNode.recycle()
                                }
                                @Suppress("DEPRECATION")
                                realRootNode.recycle()
                            }
                        }

                        @Suppress("DEPRECATION")
                        realRootNode.recycle()
                    }
                } finally {
                    // Recycle all AccessibilityWindowInfo objects for consistency
                    for (w in realWindows) {
                        @Suppress("DEPRECATION")
                        w.recycle()
                    }
                }

                return Result.failure(
                    NoSuchElementException(
                        "Node '$nodeId' not found in any window's accessibility tree",
                    ),
                )
            }

            // Degraded-mode fallback: getAccessibilityWindows() returned empty,
            // fall back to getRootNode() (same fallback as getFreshWindows()).
            Log.w(TAG, "getAccessibilityWindows() returned empty, falling back to getRootNode()")
            val rootNode =
                service.getRootNode()
                    ?: return Result.failure(
                        IllegalStateException("No root node available"),
                    )

            for (windowData in windows) {
                val realNode = findAccessibilityNodeByNodeId(rootNode, nodeId, windowData.tree)
                if (realNode != null) {
                    return try {
                        val result = action(realNode)
                        if (result.isSuccess) {
                            Log.d(
                                TAG,
                                "Node action '$actionName' succeeded (degraded) on node '$nodeId'",
                            )
                        } else {
                            Log.w(
                                TAG,
                                "Node action '$actionName' failed (degraded) on node '$nodeId': " +
                                    "${result.exceptionOrNull()?.message}",
                            )
                        }
                        result
                    } finally {
                        // Guard against double-recycle: the matched node can be the root itself
                        if (realNode !== rootNode) {
                            @Suppress("DEPRECATION")
                            realNode.recycle()
                        }
                        @Suppress("DEPRECATION")
                        rootNode.recycle()
                    }
                }
            }

            @Suppress("DEPRECATION")
            rootNode.recycle()

            return Result.failure(
                NoSuchElementException("Node '$nodeId' not found in any window's accessibility tree"),
            )
        }

        private fun performGlobalAction(
            action: Int,
            actionName: String,
        ): Result<Unit> {
            val service =
                McpAccessibilityService.instance
                    ?: return Result.failure(
                        IllegalStateException("Accessibility service is not available"),
                    )

            val success = service.performGlobalAction(action)
            return if (success) {
                Log.d(TAG, "Global action '$actionName' succeeded")
                Result.success(Unit)
            } else {
                Log.w(TAG, "Global action '$actionName' failed")
                Result.failure(RuntimeException("Global action '$actionName' failed"))
            }
        }

        private suspend fun dispatchSingleStrokeGesture(
            stroke: GestureDescription.StrokeDescription,
            description: String,
        ): Result<Unit> {
            val service =
                McpAccessibilityService.instance
                    ?: return Result.failure(
                        IllegalStateException("Accessibility service is not available"),
                    )

            val gesture =
                GestureDescription
                    .Builder()
                    .addStroke(stroke)
                    .build()

            return dispatchGesture(service, gesture, description)
        }

        private suspend fun dispatchGesture(
            service: McpAccessibilityService,
            gesture: GestureDescription,
            description: String,
        ): Result<Unit> =
            withTimeoutOrNull(GESTURE_TIMEOUT_MS) {
                suspendCancellableCoroutine { continuation ->
                    val callback =
                        object :
                            android.accessibilityservice.AccessibilityService.GestureResultCallback() {
                            override fun onCompleted(gestureDescription: GestureDescription?) {
                                Log.d(TAG, "Gesture completed: $description")
                                if (continuation.isActive) {
                                    continuation.resume(Result.success(Unit))
                                }
                            }

                            override fun onCancelled(gestureDescription: GestureDescription?) {
                                Log.w(TAG, "Gesture cancelled: $description")
                                if (continuation.isActive) {
                                    continuation.resume(
                                        Result.failure(
                                            RuntimeException("Gesture cancelled: $description"),
                                        ),
                                    )
                                }
                            }
                        }

                    val dispatched = service.dispatchGesture(gesture, callback, null)
                    if (!dispatched) {
                        Log.e(TAG, "Failed to dispatch gesture: $description")
                        if (continuation.isActive) {
                            continuation.resume(
                                Result.failure(
                                    RuntimeException("Failed to dispatch gesture: $description"),
                                ),
                            )
                        }
                    }
                }
            } ?: run {
                Log.e(TAG, "Gesture timed out after ${GESTURE_TIMEOUT_MS}ms: $description")
                Result.failure(
                    RuntimeException("Gesture timed out after ${GESTURE_TIMEOUT_MS}ms: $description"),
                )
            }

        /**
         * Recursively walks the real node tree and the parsed tree in parallel.
         * When a parsed node's ID matches [targetNodeId], returns the corresponding real node.
         */
        @Suppress("ReturnCount")
        private fun walkAndMatch(
            realNode: AccessibilityNodeInfo,
            parsedNode: AccessibilityNodeData,
            targetNodeId: String,
            recycleOnMismatch: Boolean,
        ): AccessibilityNodeInfo? {
            if (parsedNode.id == targetNodeId) {
                return realNode
            }

            val childCount = realNode.childCount
            val parsedChildCount = parsedNode.children.size
            val minCount = minOf(childCount, parsedChildCount)

            for (i in 0 until minCount) {
                val realChild = realNode.getChild(i) ?: continue
                val parsedChild = parsedNode.children[i]

                val found = walkAndMatch(realChild, parsedChild, targetNodeId, recycleOnMismatch = true)
                if (found != null) {
                    // Recycle the current intermediate node — it is NOT the target.
                    // The target (found) is deeper in the subtree or is realChild itself.
                    if (recycleOnMismatch) {
                        @Suppress("DEPRECATION")
                        realNode.recycle()
                    }
                    return found
                }
            }

            if (recycleOnMismatch) {
                @Suppress("DEPRECATION")
                realNode.recycle()
            }

            return null
        }

        private fun validateCoordinates(
            x: Float,
            y: Float,
        ): Result<Unit>? {
            if (x < 0f || y < 0f) {
                return Result.failure(
                    IllegalArgumentException(
                        "Coordinates must be non-negative: ($x, $y)",
                    ),
                )
            }
            return null
        }

        companion object {
            private const val TAG = "MCP:ActionExecutor"
            private const val TAP_DURATION_MS = 50L
            private const val DOUBLE_TAP_GAP_MS = 100L
            private const val PINCH_BASE_DISTANCE = 100f
            private const val MIN_SCROLL_DISTANCE = 1f
            private const val GESTURE_TIMEOUT_MS = 10_000L
            private const val MIN_DRAG_TOUCH_SLOPS = 2
        }
    }
