package com.danielealbano.androidremotecontrolmcp.services.accessibility

import android.graphics.Rect
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@DisplayName("AccessibilityTreeParser")
class AccessibilityTreeParserTest {
    private lateinit var parser: AccessibilityTreeParser

    @BeforeEach
    fun setUp() {
        parser = AccessibilityTreeParser()
    }

    @Suppress("LongParameterList")
    private fun createMockNode(
        className: String? = "android.widget.TextView",
        text: CharSequence? = null,
        contentDescription: CharSequence? = null,
        resourceId: String? = null,
        boundsLeft: Int = 0,
        boundsTop: Int = 0,
        boundsRight: Int = 100,
        boundsBottom: Int = 50,
        clickable: Boolean = false,
        longClickable: Boolean = false,
        focusable: Boolean = false,
        scrollable: Boolean = false,
        editable: Boolean = false,
        enabled: Boolean = true,
        visibleToUser: Boolean = true,
        childCount: Int = 0,
        children: List<AccessibilityNodeInfo> = emptyList(),
        actions: List<AccessibilityNodeInfo.AccessibilityAction> = emptyList(),
    ): AccessibilityNodeInfo {
        val node = mockk<AccessibilityNodeInfo>(relaxed = true)
        every { node.className } returns className
        every { node.text } returns text
        every { node.contentDescription } returns contentDescription
        every { node.viewIdResourceName } returns resourceId
        every { node.isClickable } returns clickable
        every { node.isLongClickable } returns longClickable
        every { node.isFocusable } returns focusable
        every { node.isScrollable } returns scrollable
        every { node.isEditable } returns editable
        every { node.isEnabled } returns enabled
        every { node.isVisibleToUser } returns visibleToUser
        every { node.childCount } returns childCount
        every { node.actionList } returns actions

        val rectSlot = slot<Rect>()
        every { node.getBoundsInScreen(capture(rectSlot)) } answers {
            rectSlot.captured.left = boundsLeft
            rectSlot.captured.top = boundsTop
            rectSlot.captured.right = boundsRight
            rectSlot.captured.bottom = boundsBottom
        }

        for (i in children.indices) {
            every { node.getChild(i) } returns children[i]
        }

        @Suppress("DEPRECATION")
        every { node.recycle() } just runs

        return node
    }

    @Nested
    @DisplayName("parseTree")
    inner class ParseTree {
        @Test
        @DisplayName("parses single node with all properties")
        fun parsesSingleNodeWithAllProperties() {
            // Arrange
            val node =
                createMockNode(
                    className = "android.widget.Button",
                    text = "Click me",
                    contentDescription = "Action button",
                    resourceId = "com.example:id/btn_action",
                    boundsLeft = 10,
                    boundsTop = 20,
                    boundsRight = 200,
                    boundsBottom = 80,
                    clickable = true,
                    longClickable = true,
                    focusable = true,
                    scrollable = false,
                    editable = false,
                    enabled = true,
                    visibleToUser = true,
                )

            // Act
            val result = parser.parseTree(node)

            // Assert
            assertNotNull(result.id)
            assertTrue(result.id.startsWith("node_"))
            assertEquals("android.widget.Button", result.className)
            assertEquals("Click me", result.text)
            assertEquals("Action button", result.contentDescription)
            assertEquals("com.example:id/btn_action", result.resourceId)
            assertEquals(BoundsData(10, 20, 200, 80), result.bounds)
            assertTrue(result.clickable)
            assertTrue(result.longClickable)
            assertTrue(result.focusable)
            assertFalse(result.scrollable)
            assertFalse(result.editable)
            assertTrue(result.enabled)
            assertTrue(result.visible)
            assertTrue(result.children.isEmpty())
        }

        @Test
        @DisplayName("parses node with null text and contentDescription")
        fun parsesNodeWithNullTextAndContentDescription() {
            // Arrange
            val node =
                createMockNode(
                    text = null,
                    contentDescription = null,
                    resourceId = null,
                )

            // Act
            val result = parser.parseTree(node)

            // Assert
            assertNull(result.text)
            assertNull(result.contentDescription)
            assertNull(result.resourceId)
        }

        @Test
        @DisplayName("parses nested tree with parent and children")
        fun parsesNestedTreeWithParentAndChildren() {
            // Arrange
            val child1 =
                createMockNode(
                    className = "android.widget.Button",
                    text = "Button 1",
                    boundsLeft = 0,
                    boundsTop = 0,
                    boundsRight = 100,
                    boundsBottom = 50,
                    clickable = true,
                )
            val child2 =
                createMockNode(
                    className = "android.widget.Button",
                    text = "Button 2",
                    boundsLeft = 100,
                    boundsTop = 0,
                    boundsRight = 200,
                    boundsBottom = 50,
                    clickable = true,
                )
            val parent =
                createMockNode(
                    className = "android.widget.LinearLayout",
                    boundsLeft = 0,
                    boundsTop = 0,
                    boundsRight = 200,
                    boundsBottom = 50,
                    childCount = 2,
                    children = listOf(child1, child2),
                )

            // Act
            val result = parser.parseTree(parent)

            // Assert
            assertEquals("android.widget.LinearLayout", result.className)
            assertEquals(2, result.children.size)
            assertEquals("Button 1", result.children[0].text)
            assertEquals("Button 2", result.children[1].text)
            assertTrue(result.children[0].clickable)
            assertTrue(result.children[1].clickable)
        }

        @Test
        @DisplayName("parses deep tree with 3 levels")
        fun parsesDeepTreeWith3Levels() {
            // Arrange
            val grandchild =
                createMockNode(
                    className = "android.widget.TextView",
                    text = "Deep text",
                )
            val child =
                createMockNode(
                    className = "android.widget.FrameLayout",
                    childCount = 1,
                    children = listOf(grandchild),
                )
            val root =
                createMockNode(
                    className = "android.widget.LinearLayout",
                    childCount = 1,
                    children = listOf(child),
                )

            // Act
            val result = parser.parseTree(root)

            // Assert
            assertEquals(1, result.children.size)
            assertEquals(1, result.children[0].children.size)
            assertEquals("Deep text", result.children[0].children[0].text)
        }

        @Test
        @DisplayName("does not recycle root node")
        fun doesNotRecycleRootNode() {
            // Arrange
            val node = createMockNode()

            // Act
            parser.parseTree(node)

            // Assert
            @Suppress("DEPRECATION")
            verify(exactly = 0) { node.recycle() }
        }

        @Test
        @DisplayName("recycles child nodes after parsing")
        fun recyclesChildNodesAfterParsing() {
            // Arrange
            val child = createMockNode(text = "Child")
            val parent =
                createMockNode(
                    childCount = 1,
                    children = listOf(child),
                )

            // Act
            parser.parseTree(parent)

            // Assert
            @Suppress("DEPRECATION")
            verify(exactly = 1) { child.recycle() }
        }

        @Test
        @DisplayName("truncates subtree when MAX_TREE_DEPTH is exceeded")
        fun truncatesSubtreeAtMaxDepth() {
            // Arrange - mock Log since truncation logs a warning
            mockkStatic(Log::class)
            every { Log.w(any(), any<String>()) } returns 0

            try {
                // Build a chain of nodes deeper than MAX_TREE_DEPTH
                val targetDepth = AccessibilityTreeParser.MAX_TREE_DEPTH + 2
                var deepest = createMockNode(text = "DeepLeaf")
                for (i in targetDepth - 1 downTo 1) {
                    deepest =
                        createMockNode(
                            className = "android.widget.FrameLayout",
                            childCount = 1,
                            children = listOf(deepest),
                        )
                }

                // Act
                val result = parser.parseTree(deepest)

                // Assert - walk the tree and verify it stops at MAX_TREE_DEPTH
                var node = result
                var depth = 0
                while (node.children.isNotEmpty()) {
                    node = node.children[0]
                    depth++
                }

                // The tree should be truncated at MAX_TREE_DEPTH (node at depth 100 has no children)
                assertTrue(
                    depth <= AccessibilityTreeParser.MAX_TREE_DEPTH,
                    "Expected tree depth <= ${AccessibilityTreeParser.MAX_TREE_DEPTH} but was $depth",
                )
            } finally {
                unmockkStatic(Log::class)
            }
        }
    }

    @Nested
    @DisplayName("isNodeVisible")
    inner class IsNodeVisible {
        private val nonEmptyBounds = BoundsData(0, 0, 100, 50)

        @Test
        @DisplayName("returns true for visible node with non-empty bounds")
        fun returnsTrueForVisibleNode() {
            // Arrange
            val node = createMockNode(visibleToUser = true)

            // Act & Assert
            assertTrue(parser.isNodeVisible(node, nonEmptyBounds, nonEmptyBounds))
        }

        @Test
        @DisplayName("returns false for invisible node")
        fun returnsFalseForInvisibleNode() {
            // Arrange
            val node = createMockNode(visibleToUser = false)

            // Act & Assert
            assertFalse(parser.isNodeVisible(node, nonEmptyBounds, nonEmptyBounds))
        }

        @Test
        @DisplayName("returns false for visible node with zero height bounds")
        fun returnsFalseForZeroHeightBounds() {
            // Arrange
            val node = createMockNode(visibleToUser = true)

            // Act & Assert
            assertFalse(parser.isNodeVisible(node, BoundsData(149, 319, 1072, 319), nonEmptyBounds))
        }

        @Test
        @DisplayName("returns false for visible node with zero width bounds")
        fun returnsFalseForZeroWidthBounds() {
            // Arrange
            val node = createMockNode(visibleToUser = true)

            // Act & Assert
            assertFalse(parser.isNodeVisible(node, BoundsData(1200, 319, 1200, 500), nonEmptyBounds))
        }

        @Test
        @DisplayName("returns false for visible node with inverted bounds")
        fun returnsFalseForInvertedBounds() {
            // Arrange
            val node = createMockNode(visibleToUser = true)

            // Act & Assert
            assertFalse(parser.isNodeVisible(node, BoundsData(100, 50, 10, 20), nonEmptyBounds))
        }

        @Test
        @DisplayName("marks clamped zero-height parent not visible while keeping visible descendants")
        fun marksZeroHeightParentNotVisibleButKeepsDescendants() {
            // Arrange
            val visibleChild =
                createMockNode(
                    text = "Visible child",
                    boundsLeft = 10,
                    boundsTop = 400,
                    boundsRight = 200,
                    boundsBottom = 460,
                    visibleToUser = true,
                )
            val clampedParent =
                createMockNode(
                    boundsLeft = 149,
                    boundsTop = 319,
                    boundsRight = 1072,
                    boundsBottom = 319,
                    visibleToUser = true,
                    childCount = 1,
                    children = listOf(visibleChild),
                )

            // Act
            val parsed = parser.parseTree(clampedParent)

            // Assert
            assertFalse(parsed.visible)
            assertTrue(parsed.children.single().visible)
        }

        @Test
        @DisplayName("marks leaf returned at MAX_TREE_DEPTH with zero-area bounds as not visible")
        fun marksMaxDepthLeafWithZeroAreaBoundsNotVisible() {
            // Arrange
            mockkStatic(Log::class)
            every { Log.w(any(), any<String>()) } returns 0
            try {
                val node =
                    createMockNode(
                        visibleToUser = true,
                        boundsLeft = 149,
                        boundsTop = 319,
                        boundsRight = 1072,
                        boundsBottom = 319,
                    )

                // Act
                val result =
                    parser.parseNode(
                        node = node,
                        depth = AccessibilityTreeParser.MAX_TREE_DEPTH,
                        index = 0,
                        parentId = "root",
                        recycleNode = false,
                    )

                // Assert
                assertFalse(result.visible)
            } finally {
                unmockkStatic(Log::class)
            }
        }
    }

    @Nested
    @DisplayName("Chromium offscreen extra")
    inner class ChromiumOffscreenExtra {
        private val screen = BoundsData(0, 0, 1080, 2400)

        private val hiddenInputRoles = listOf("checkBox", "radioButton", "switch")

        /**
         * Extras with the offscreen key set to [value], or without the key when [value] is null, and
         * the Chromium [role].
         */
        private fun extrasWithOffscreen(
            value: Boolean?,
            role: String = "staticText",
        ): Bundle {
            val extras = mockk<Bundle>(relaxed = true)
            every { extras.getBoolean("AccessibilityNodeInfo.offscreen", any()) } answers { value ?: secondArg() }
            every { extras.getString("AccessibilityNodeInfo.chromeRole") } returns role
            return extras
        }

        private fun webNode(
            offscreen: Boolean?,
            top: Int,
            bottom: Int,
            role: String = "staticText",
        ): AccessibilityNodeInfo {
            val node = createMockNode(boundsLeft = 48, boundsTop = top, boundsRight = 672, boundsBottom = bottom)
            every { node.extras } returns extrasWithOffscreen(offscreen, role)
            return node
        }

        /** A screen-sized root holding [child] directly, with no scrollable ancestor. */
        private fun onScreen(child: AccessibilityNodeInfo): AccessibilityNodeInfo =
            createMockNode(boundsRight = 1080, boundsBottom = 2400, childCount = 1, children = listOf(child))

        /** A screen-sized root holding a scrollable box at y 454..1064 that holds [child]. */
        private fun inScroller(child: AccessibilityNodeInfo): AccessibilityNodeInfo {
            val scroller =
                createMockNode(
                    boundsLeft = 48,
                    boundsTop = 454,
                    boundsRight = 672,
                    boundsBottom = 1064,
                    scrollable = true,
                    childCount = 1,
                    children = listOf(child),
                )
            return createMockNode(boundsRight = 1080, boundsBottom = 2400, childCount = 1, children = listOf(scroller))
        }

        /** A web container at y [top]..[bottom], with the offscreen extra set to [offscreen], holding [children]. */
        private fun webContainer(
            top: Int,
            bottom: Int,
            children: List<AccessibilityNodeInfo>,
            offscreen: Boolean = false,
            scrollable: Boolean = false,
        ): AccessibilityNodeInfo {
            val node =
                createMockNode(
                    boundsLeft = 48,
                    boundsTop = top,
                    boundsRight = 672,
                    boundsBottom = bottom,
                    scrollable = scrollable,
                    childCount = children.size,
                    children = children,
                )
            every { node.extras } returns extrasWithOffscreen(offscreen, role = "genericContainer")
            return node
        }

        private fun parsedScrollerChild(root: AccessibilityNodeInfo): AccessibilityNodeData =
            parser
                .parseTree(root)
                .children
                .single()
                .children
                .single()

        @Test
        @DisplayName("marks a flagged node outside its scrollable ancestor's box not visible")
        fun marksFlaggedNodeOutsideScrollerNotVisible() {
            // Arrange
            val root = inScroller(webNode(offscreen = true, top = 1076, bottom = 1196))

            // Act
            val parsed = parsedScrollerChild(root)

            // Assert
            assertFalse(parsed.visible)
        }

        @Test
        @DisplayName("marks a flagged node inside its scrollable ancestor's box not visible")
        fun marksFlaggedNodeInsideScrollerNotVisible() {
            // Arrange
            val root = inScroller(webNode(offscreen = true, top = 600, bottom = 700))

            // Act
            val parsed = parsedScrollerChild(root)

            // Assert
            assertFalse(parsed.visible)
        }

        @Test
        @DisplayName("keeps a flagged checkbox, radio button or switch inside its scrollable ancestor's box visible")
        fun keepsFlaggedHiddenInputInsideScrollerVisible() {
            for (role in hiddenInputRoles) {
                // Arrange
                val root = inScroller(webNode(offscreen = true, top = 600, bottom = 700, role = role))

                // Act
                val parsed = parsedScrollerChild(root)

                // Assert
                assertTrue(parsed.visible, role)
            }
        }

        @Test
        @DisplayName("keeps a node without the extra, or with it false, visible outside its scrollable ancestor's box")
        fun keepsUnflaggedNodeOutsideScrollerVisible() {
            // Arrange
            val withoutKey = inScroller(webNode(offscreen = null, top = 1076, bottom = 1196))
            val withFalse = inScroller(webNode(offscreen = false, top = 1076, bottom = 1196))

            // Act
            val parsedWithoutKey = parsedScrollerChild(withoutKey)
            val parsedWithFalse = parsedScrollerChild(withFalse)

            // Assert
            assertTrue(parsedWithoutKey.visible)
            assertTrue(parsedWithFalse.visible)
        }

        @Test
        @DisplayName("keeps a native node without extras visible outside its scrollable ancestor's box")
        fun keepsNativeNodeOutsideScrollerVisible() {
            // Arrange
            val native = createMockNode(boundsLeft = 48, boundsTop = 1076, boundsRight = 672, boundsBottom = 1196)
            every { native.extras } returns null

            // Act
            val parsed = parsedScrollerChild(inScroller(native))

            // Assert
            assertTrue(parsed.visible)
        }

        @Test
        @DisplayName("marks a flagged node on screen not visible when no scrollable ancestor clips it")
        fun marksFlaggedNodeNotVisibleWithoutScrollableAncestor() {
            // Arrange
            val root = onScreen(webNode(offscreen = true, top = 442, bottom = 480, role = "paragraph"))

            // Act
            val parsed = parser.parseTree(root).children.single()

            // Assert
            assertFalse(parsed.visible)
        }

        @Test
        @DisplayName("keeps a flagged checkbox, radio button or switch visible when no scrollable ancestor clips it")
        fun keepsFlaggedHiddenInputVisibleWithoutScrollableAncestor() {
            for (role in hiddenInputRoles) {
                // Arrange
                val root = onScreen(webNode(offscreen = true, top = 372, bottom = 410, role = role))

                // Act
                val parsed = parser.parseTree(root).children.single()

                // Assert
                assertTrue(parsed.visible, role)
            }
        }

        @Test
        @DisplayName("clips by every scrollable ancestor, not only the nearest one")
        fun clipsByEveryScrollableAncestor() {
            // Arrange
            val flagged = webNode(offscreen = true, top = 1010, bottom = 1060, role = "checkBox")
            val inner =
                createMockNode(
                    boundsLeft = 48,
                    boundsTop = 454,
                    boundsRight = 672,
                    boundsBottom = 1064,
                    scrollable = true,
                    childCount = 1,
                    children = listOf(flagged),
                )
            val outer =
                createMockNode(
                    boundsRight = 1080,
                    boundsBottom = 1000,
                    scrollable = true,
                    childCount = 1,
                    children = listOf(inner),
                )

            // Act
            val parsed =
                parser
                    .parseTree(onScreen(outer))
                    .children
                    .single()
                    .children
                    .single()
                    .children
                    .single()

            // Assert
            assertFalse(parsed.visible)
        }

        @Test
        @DisplayName("keeps a flagged checkbox partly inside its scrollable ancestor's box visible")
        fun keepsFlaggedCheckboxPartlyInsideScrollerVisible() {
            // Arrange
            val root = inScroller(webNode(offscreen = true, top = 1000, bottom = 1100, role = "checkBox"))

            // Act
            val parsed = parsedScrollerChild(root)

            // Assert
            assertTrue(parsed.visible)
        }

        @Test
        @DisplayName("marks a flagged checkbox that only touches the edge of its scrollable ancestor's box not visible")
        fun marksFlaggedCheckboxTouchingScrollerEdgeNotVisible() {
            // Arrange
            val root = inScroller(webNode(offscreen = true, top = 1064, bottom = 1180, role = "checkBox"))

            // Act
            val parsed = parsedScrollerChild(root)

            // Assert
            assertFalse(parsed.visible)
        }

        @Test
        @DisplayName("marks a flagged checkbox not visible when nested scrollable boxes leave no area to show it")
        fun marksFlaggedCheckboxNotVisibleUnderEmptyClip() {
            // Arrange
            fun nested(innerTop: Int): AccessibilityNodeInfo {
                val flagged = webNode(offscreen = true, top = 1000, bottom = 1200, role = "checkBox")
                val inner =
                    createMockNode(
                        boundsTop = innerTop,
                        boundsRight = 1080,
                        boundsBottom = 1600,
                        scrollable = true,
                        childCount = 1,
                        children = listOf(flagged),
                    )
                return inScroller(inner)
            }

            // Act
            val touching = parser.parseTree(nested(innerTop = 1064))
            val apart = parser.parseTree(nested(innerTop = 1100))

            // Assert
            assertFalse(
                touching.children
                    .single()
                    .children
                    .single()
                    .children
                    .single()
                    .visible,
            )
            assertFalse(
                apart.children
                    .single()
                    .children
                    .single()
                    .children
                    .single()
                    .visible,
            )
        }

        @Test
        @DisplayName("restarts the scroll area from the root below a web element drawn outside the scrollable box")
        fun restartsScrollAreaFromRootBelowElementDrawnOutsideScroller() {
            // Arrange
            val inside = webNode(offscreen = true, top = 244, bottom = 282, role = "checkBox")
            val belowElement = webNode(offscreen = true, top = 340, bottom = 380, role = "checkBox")
            val belowRoot = webNode(offscreen = true, top = 2500, bottom = 2600, role = "checkBox")
            val bar = webContainer(top = 212, bottom = 336, children = listOf(inside, belowElement, belowRoot))

            // Act
            val parsed = parsedScrollerChild(inScroller(bar)).children

            // Assert
            assertTrue(parsed[0].visible)
            assertTrue(parsed[1].visible)
            assertFalse(parsed[2].visible)
        }

        @Test
        @DisplayName("marks a flagged checkbox not visible when its web container overlaps the scrollable box")
        fun marksFlaggedCheckboxNotVisibleWhenContainerOverlapsScroller() {
            // Arrange
            val checkbox = webNode(offscreen = true, top = 1068, bottom = 1100, role = "checkBox")
            val root = inScroller(webContainer(top = 1062, bottom = 1142, children = listOf(checkbox)))

            // Act
            val parsed = parsedScrollerChild(root).children.single()

            // Assert
            assertFalse(parsed.visible)
        }

        @Test
        @DisplayName("marks a flagged checkbox not visible under a flagged web or a native container outside the box")
        fun marksFlaggedCheckboxNotVisibleUnderFlaggedOrNativeContainerOutsideScroller() {
            // Arrange
            val inFlagged = webNode(offscreen = true, top = 244, bottom = 282, role = "checkBox")
            val flagged = webContainer(top = 212, bottom = 336, children = listOf(inFlagged), offscreen = true)
            val inNative = webNode(offscreen = true, top = 244, bottom = 282, role = "checkBox")
            val native =
                createMockNode(
                    boundsLeft = 48,
                    boundsTop = 212,
                    boundsRight = 672,
                    boundsBottom = 336,
                    childCount = 1,
                    children = listOf(inNative),
                )
            every { native.extras } returns null

            // Act
            val parsedInFlagged = parsedScrollerChild(inScroller(flagged)).children.single()
            val parsedInNative = parsedScrollerChild(inScroller(native)).children.single()

            // Assert
            assertFalse(parsedInFlagged.visible)
            assertFalse(parsedInNative.visible)
        }

        @Test
        @DisplayName("clips by a scrollable web element drawn outside its scrollable ancestor's box")
        fun clipsByScrollableElementDrawnOutsideScroller() {
            // Arrange
            val inside = webNode(offscreen = true, top = 244, bottom = 282, role = "checkBox")
            val outside = webNode(offscreen = true, top = 360, bottom = 398, role = "checkBox")
            val popup = webContainer(top = 212, bottom = 336, children = listOf(inside, outside), scrollable = true)

            // Act
            val parsed = parsedScrollerChild(inScroller(popup)).children

            // Assert
            assertTrue(parsed[0].visible)
            assertFalse(parsed[1].visible)
        }

        @Test
        @DisplayName("returns whether a flagged checkbox overlaps the scroll clip, and false for other flagged nodes")
        fun isNodeVisibleComparesFlaggedCheckboxWithScrollClip() {
            // Arrange
            val checkbox = webNode(offscreen = true, top = 1076, bottom = 1196, role = "checkBox")
            val text = webNode(offscreen = true, top = 1076, bottom = 1196)
            val bounds = BoundsData(48, 1076, 672, 1196)

            // Act & Assert
            assertTrue(parser.isNodeVisible(checkbox, bounds, screen))
            assertFalse(parser.isNodeVisible(checkbox, bounds, BoundsData(48, 454, 672, 1064)))
            assertFalse(parser.isNodeVisible(text, bounds, screen))
        }

        @Test
        @DisplayName("returns false when isVisibleToUser is false whatever the offscreen extra")
        fun returnsFalseWhenIsVisibleToUserIsFalse() {
            // Arrange
            val withFalse = createMockNode(visibleToUser = false)
            every { withFalse.extras } returns extrasWithOffscreen(false)
            val withoutKey = createMockNode(visibleToUser = false)
            every { withoutKey.extras } returns extrasWithOffscreen(null)
            val flaggedCheckbox = createMockNode(visibleToUser = false)
            every { flaggedCheckbox.extras } returns extrasWithOffscreen(true, role = "checkBox")

            // Act & Assert
            assertFalse(parser.isNodeVisible(withFalse, BoundsData(0, 0, 100, 50), screen))
            assertFalse(parser.isNodeVisible(withoutKey, BoundsData(0, 0, 100, 50), screen))
            assertFalse(parser.isNodeVisible(flaggedCheckbox, BoundsData(0, 0, 100, 50), screen))
        }
    }

    @Nested
    @DisplayName("generateNodeId")
    inner class GenerateNodeId {
        @Test
        @DisplayName("generates stable IDs for same input")
        fun generatesStableIdsForSameInput() {
            // Arrange
            val node =
                createMockNode(
                    className = "android.widget.Button",
                    resourceId = "com.example:id/button",
                )
            val bounds = BoundsData(10, 20, 100, 80)

            // Act
            val id1 = parser.generateNodeId(node, bounds, 0, 0, "root")
            val id2 = parser.generateNodeId(node, bounds, 0, 0, "root")

            // Assert
            assertEquals(id1, id2)
        }

        @Test
        @DisplayName("generates different IDs for different positions")
        fun generatesDifferentIdsForDifferentPositions() {
            // Arrange
            val node =
                createMockNode(
                    className = "android.widget.Button",
                    resourceId = "com.example:id/button",
                )
            val bounds = BoundsData(10, 20, 100, 80)

            // Act
            val id1 = parser.generateNodeId(node, bounds, 0, 0, "root")
            val id2 = parser.generateNodeId(node, bounds, 0, 1, "root")

            // Assert
            assertTrue(id1 != id2)
        }

        @Test
        @DisplayName("generates IDs with node_ prefix")
        fun generatesIdsWithNodePrefix() {
            // Arrange
            val node = createMockNode()
            val bounds = BoundsData(0, 0, 100, 50)

            // Act
            val id = parser.generateNodeId(node, bounds, 0, 0, "root")

            // Assert
            assertTrue(id.startsWith("node_"))
        }
    }

    @Nested
    @DisplayName("parseTree with nodeMap")
    inner class ParseTreeWithNodeMap {
        @Test
        @DisplayName("does not recycle children when nodeMap is provided")
        fun parseTreeWithNodeMapDoesNotRecycleChildren() {
            // Arrange
            val child1 = createMockNode(text = "Child 1")
            val child2 = createMockNode(text = "Child 2")
            val root =
                createMockNode(
                    className = "android.widget.LinearLayout",
                    childCount = 2,
                    children = listOf(child1, child2),
                )
            val nodeMap = mutableMapOf<String, CachedNode>()

            // Act
            parser.parseTree(root, nodeMap = nodeMap)

            // Assert
            @Suppress("DEPRECATION")
            verify(exactly = 0) { child1.recycle() }
            @Suppress("DEPRECATION")
            verify(exactly = 0) { child2.recycle() }
            assertEquals(3, nodeMap.size)
        }

        @Test
        @DisplayName("populates nodeMap with correct metadata")
        fun parseTreePopulatesNodeMap() {
            // Arrange
            val child1 =
                createMockNode(
                    className = "android.widget.Button",
                    text = "Button 1",
                    boundsLeft = 0,
                    boundsTop = 0,
                    boundsRight = 100,
                    boundsBottom = 50,
                )
            val child2 =
                createMockNode(
                    className = "android.widget.Button",
                    text = "Button 2",
                    boundsLeft = 100,
                    boundsTop = 0,
                    boundsRight = 200,
                    boundsBottom = 50,
                )
            val root =
                createMockNode(
                    className = "android.widget.LinearLayout",
                    boundsLeft = 0,
                    boundsTop = 0,
                    boundsRight = 200,
                    boundsBottom = 50,
                    childCount = 2,
                    children = listOf(child1, child2),
                )
            val nodeMap = mutableMapOf<String, CachedNode>()

            // Act
            val result = parser.parseTree(root, nodeMap = nodeMap)

            // Assert
            assertEquals(3, nodeMap.size)

            val rootNodeId = result.id
            val child1NodeId = result.children[0].id
            val child2NodeId = result.children[1].id

            assertTrue(nodeMap.containsKey(rootNodeId))
            assertTrue(nodeMap.containsKey(child1NodeId))
            assertTrue(nodeMap.containsKey(child2NodeId))

            val rootCached = nodeMap[rootNodeId]!!
            assertEquals(root, rootCached.node)
            assertEquals(0, rootCached.depth)
            assertEquals(0, rootCached.index)
            assertEquals("root", rootCached.parentId)

            val child1Cached = nodeMap[child1NodeId]!!
            assertEquals(child1, child1Cached.node)
            assertEquals(1, child1Cached.depth)
            assertEquals(0, child1Cached.index)
            assertEquals(rootNodeId, child1Cached.parentId)

            val child2Cached = nodeMap[child2NodeId]!!
            assertEquals(child2, child2Cached.node)
            assertEquals(1, child2Cached.depth)
            assertEquals(1, child2Cached.index)
            assertEquals(rootNodeId, child2Cached.parentId)
        }

        @Test
        @DisplayName("populates nodeMap with window-scoped rootParentId")
        fun parseTreeWithDifferentRootParentIdPopulatesNodeMap() {
            // Arrange
            val child = createMockNode(text = "Child")
            val root =
                createMockNode(
                    className = "android.widget.FrameLayout",
                    childCount = 1,
                    children = listOf(child),
                )
            val nodeMap = mutableMapOf<String, CachedNode>()

            // Act
            val result = parser.parseTree(root, rootParentId = "root_w42", nodeMap = nodeMap)

            // Assert
            assertEquals(2, nodeMap.size)

            val rootCached = nodeMap[result.id]!!
            assertEquals("root_w42", rootCached.parentId)

            val childCached = nodeMap[result.children[0].id]!!
            assertEquals(result.id, childCached.parentId)
        }

        @Test
        @DisplayName("nodeMap includes root node even when no children")
        fun parseTreeNodeMapIncludesRootNode() {
            // Arrange
            val root =
                createMockNode(
                    className = "android.widget.TextView",
                    text = "Alone",
                )
            val nodeMap = mutableMapOf<String, CachedNode>()

            // Act
            val result = parser.parseTree(root, nodeMap = nodeMap)

            // Assert
            assertEquals(1, nodeMap.size)
            assertTrue(nodeMap.containsKey(result.id))

            val cached = nodeMap[result.id]!!
            assertEquals(root, cached.node)
            assertEquals(0, cached.depth)
            assertEquals(0, cached.index)
            assertEquals("root", cached.parentId)
        }

        @Test
        @DisplayName("multiple parseTree calls accumulate into same nodeMap")
        fun multipleParseTreeCallsAccumulateIntoSameNodeMap() {
            // Arrange
            val child1 =
                createMockNode(
                    text = "Child W0",
                    boundsLeft = 0,
                    boundsTop = 0,
                    boundsRight = 50,
                    boundsBottom = 50,
                )
            val root1 =
                createMockNode(
                    className = "android.widget.FrameLayout",
                    boundsLeft = 0,
                    boundsTop = 0,
                    boundsRight = 100,
                    boundsBottom = 100,
                    childCount = 1,
                    children = listOf(child1),
                )
            val child2 =
                createMockNode(
                    text = "Child W1",
                    boundsLeft = 0,
                    boundsTop = 0,
                    boundsRight = 60,
                    boundsBottom = 60,
                )
            val root2 =
                createMockNode(
                    className = "android.widget.FrameLayout",
                    boundsLeft = 0,
                    boundsTop = 0,
                    boundsRight = 100,
                    boundsBottom = 100,
                    childCount = 1,
                    children = listOf(child2),
                )
            val nodeMap = mutableMapOf<String, CachedNode>()

            // Act
            val result1 = parser.parseTree(root1, "root_w0", nodeMap)
            val result2 = parser.parseTree(root2, "root_w1", nodeMap)

            // Assert
            assertEquals(4, nodeMap.size)
            assertTrue(nodeMap.containsKey(result1.id))
            assertTrue(nodeMap.containsKey(result1.children[0].id))
            assertTrue(nodeMap.containsKey(result2.id))
            assertTrue(nodeMap.containsKey(result2.children[0].id))

            assertEquals("root_w0", nodeMap[result1.id]!!.parentId)
            assertEquals("root_w1", nodeMap[result2.id]!!.parentId)
        }
    }

    @Nested
    @DisplayName("parseTree with rootParentId")
    inner class ParseTreeWithRootParentId {
        @Test
        @DisplayName("default rootParentId preserves existing behavior")
        fun defaultRootParentIdPreservesExistingBehavior() {
            val node = createMockNode(text = "Hello")
            val resultDefault = parser.parseTree(node)
            val resultExplicit = parser.parseTree(createMockNode(text = "Hello"), "root")
            assertEquals(resultDefault.id, resultExplicit.id)
        }

        @Test
        @DisplayName("window-specific rootParentId produces different IDs")
        fun windowSpecificRootParentIdProducesDifferentIds() {
            val node1 = createMockNode(text = "Hello")
            val node2 = createMockNode(text = "Hello")
            val resultW0 = parser.parseTree(node1, "root_w0")
            val resultW1 = parser.parseTree(node2, "root_w1")
            assertNotEquals(resultW0.id, resultW1.id)
        }

        @Test
        @DisplayName("window-specific IDs differ from default IDs")
        fun windowSpecificIdsDifferFromDefault() {
            val node1 = createMockNode(text = "Hello")
            val node2 = createMockNode(text = "Hello")
            val resultDefault = parser.parseTree(node1)
            val resultW0 = parser.parseTree(node2, "root_w0")
            assertNotEquals(resultDefault.id, resultW0.id)
        }
    }

    @Nested
    @DisplayName("mapWindowType")
    inner class MapWindowType {
        @Test
        @DisplayName("maps all known window types")
        fun mapsAllKnownWindowTypes() {
            // Android AccessibilityWindowInfo type constants: APPLICATION=1, INPUT_METHOD=2,
            // SYSTEM=3, ACCESSIBILITY_OVERLAY=4, SPLIT_SCREEN_DIVIDER=5, MAGNIFICATION_OVERLAY=6
            assertEquals("APPLICATION", AccessibilityTreeParser.mapWindowType(1))
            assertEquals("INPUT_METHOD", AccessibilityTreeParser.mapWindowType(2))
            assertEquals("SYSTEM", AccessibilityTreeParser.mapWindowType(3))
            assertEquals("ACCESSIBILITY_OVERLAY", AccessibilityTreeParser.mapWindowType(4))
            assertEquals("SPLIT_SCREEN_DIVIDER", AccessibilityTreeParser.mapWindowType(5))
            assertEquals("MAGNIFICATION_OVERLAY", AccessibilityTreeParser.mapWindowType(6))
        }

        @Test
        @DisplayName("maps unknown type to UNKNOWN(N)")
        fun mapsUnknownType() {
            assertEquals("UNKNOWN(0)", AccessibilityTreeParser.mapWindowType(0))
            assertEquals("UNKNOWN(99)", AccessibilityTreeParser.mapWindowType(99))
        }
    }

    @Nested
    @DisplayName("context enrichment")
    inner class ContextEnrichment {
        @Test
        @DisplayName("parseNode reads isPassword")
        fun parseNodeReadsIsPassword() {
            val node = createMockNode()
            every { node.isPassword } returns true

            val result = parser.parseTree(node)

            assertTrue(result.isPassword)
        }

        @Test
        @DisplayName("parseNode reads hintText and drops empty")
        fun parseNodeReadsHintTextAndDropsEmpty() {
            val withHint = createMockNode()
            every { withHint.hintText } returns "Enter card number"
            assertEquals("Enter card number", parser.parseTree(withHint).hintText)

            val emptyHint = createMockNode()
            every { emptyHint.hintText } returns ""
            assertNull(parser.parseTree(emptyHint).hintText)
        }

        @Test
        @DisplayName("parseNode resolves labeledBy text with contentDescription fallback")
        @Suppress("DEPRECATION")
        fun parseNodeResolvesLabeledByWithFallback() {
            val labelWithText = mockk<AccessibilityNodeInfo>(relaxed = true)
            every { labelWithText.text } returns "Card number"
            val nodeWithTextLabel = createMockNode()
            every { nodeWithTextLabel.labeledBy } returns labelWithText
            assertEquals("Card number", parser.parseTree(nodeWithTextLabel).labeledByText)

            val labelWithDesc = mockk<AccessibilityNodeInfo>(relaxed = true)
            every { labelWithDesc.text } returns null
            every { labelWithDesc.contentDescription } returns "Email address"
            val nodeWithDescLabel = createMockNode()
            every { nodeWithDescLabel.labeledBy } returns labelWithDesc
            assertEquals("Email address", parser.parseTree(nodeWithDescLabel).labeledByText)
        }

        @Test
        @DisplayName("parseNode labeledBy failure yields null")
        @Suppress("DEPRECATION")
        fun parseNodeLabeledByFailureYieldsNull() {
            val node = createMockNode()
            every { node.labeledBy } throws IllegalStateException("stale node")

            val result = parser.parseTree(node)

            assertNull(result.labeledByText)
        }
    }

    @Nested
    @DisplayName("actions")
    inner class Actions {
        @Test
        @DisplayName("parseTree lists the labelled actions of every node")
        fun parseTreeListsLabelledActions() {
            val child =
                createMockNode(
                    actions =
                        listOf(
                            mockAction(CUSTOM_ACTION_ID, "Upvote"),
                            mockAction(AccessibilityNodeInfo.ACTION_SET_TEXT, "Edit"),
                            mockAction(CUSTOM_ACTION_ID + 1, "Downvote"),
                        ),
                )
            val root =
                createMockNode(
                    childCount = 1,
                    children = listOf(child),
                    actions = listOf(mockAction(AccessibilityNodeInfo.ACTION_CLICK, "Open post")),
                )

            val result = parser.parseTree(root)

            assertEquals(listOf("Open post"), result.actions)
            assertEquals(listOf("Upvote", "Downvote"), result.children.single().actions)
        }

        @Test
        @DisplayName("a node without labelled actions has none")
        fun nodeWithoutLabelledActionsHasNone() {
            val node = createMockNode(actions = listOf(mockAction(AccessibilityNodeInfo.ACTION_CLICK, null)))

            assertTrue(parser.parseTree(node).actions.isEmpty())
        }

        @Test
        @DisplayName("the leaf built at the maximum depth keeps its actions")
        fun maxDepthLeafKeepsActions() {
            val node = createMockNode(actions = listOf(mockAction(CUSTOM_ACTION_ID, "Upvote")))

            val result =
                parser.parseNode(
                    node = node,
                    depth = AccessibilityTreeParser.MAX_TREE_DEPTH,
                    index = 0,
                    parentId = "root",
                    recycleNode = false,
                )

            assertEquals(listOf("Upvote"), result.actions)
        }
    }
}
