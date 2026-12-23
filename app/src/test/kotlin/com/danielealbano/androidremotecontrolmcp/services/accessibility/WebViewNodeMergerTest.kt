package com.danielealbano.androidremotecontrolmcp.services.accessibility

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@DisplayName("WebViewNodeMerger")
class WebViewNodeMergerTest {
    private val merger = WebViewNodeMerger()
    private val json = Json { ignoreUnknownKeys = true }

    // ── helpers ──────────────────────────────────────────────────────────────

    // Mirrors the production tokenizer (word/url runs OR any single non-whitespace glyph) so the
    // content-preservation assertions cannot miss a dropped digit, lone letter or glyph (★/+/%/$).
    private val tokenRegex = Regex("[\\w/.:-]+|\\S")

    private fun tokens(text: String?): Set<String> =
        tokenRegex
            .findAll(text.orEmpty().lowercase())
            .map { it.value }
            .toSet()

    // Glyphs the merger adds as markdown (`# `, `- `, `![alt](url)`, `[text](url)`), not taken from any node.
    private val markdownGlyphs = setOf("#", "-", "!", "[", "]", "(", ")")

    private val baseNode =
        AccessibilityNodeData(id = "n", bounds = BoundsData(0, 0, 1, 1), enabled = true, visible = true)

    private fun node(
        id: String,
        webRole: String? = null,
        text: String? = null,
        desc: String? = null,
        children: List<AccessibilityNodeData> = emptyList(),
    ): AccessibilityNodeData =
        baseNode.copy(
            id = id,
            text = text,
            contentDescription = desc,
            webRole = webRole,
            children = children,
        )

    /** Marks a node as a clickable tap target. */
    private fun clickable(node: AccessibilityNodeData): AccessibilityNodeData = node.copy(clickable = true)

    private fun result(tree: AccessibilityNodeData): MultiWindowResult =
        MultiWindowResult(
            windows = listOf(WindowData(windowId = 1, windowType = "APPLICATION", tree = tree)),
        )

    private fun mergedTree(tree: AccessibilityNodeData): AccessibilityNodeData {
        val merged = merger.merge(result(tree))
        return merged.windows[0].tree
    }

    private fun flatten(node: AccessibilityNodeData): List<AccessibilityNodeData> {
        val descendants = node.children.flatMap { flatten(it) }
        return listOf(node) + descendants
    }

    /** Content that MUST survive: every text/contentDescription token + every image/link target URL. */
    private fun requiredTokens(node: AccessibilityNodeData): Set<String> {
        val out = HashSet<String>()
        for (n in flatten(node)) {
            out.addAll(tokens(n.text))
            out.addAll(tokens(n.contentDescription))
            if (n.webRole == "image" || n.webRole == "link") out.addAll(tokens(n.targetUrl))
        }
        return out
    }

    /**
     * Content the TSV formatter actually EMITS: the `text` and `desc` columns only. `targetUrl` is
     * NOT a TSV column, so reading it here would mask a URL that the merge failed to fold into `text`.
     */
    private fun emittedTokens(node: AccessibilityNodeData): Set<String> {
        val out = HashSet<String>()
        for (n in flatten(node)) {
            out.addAll(tokens(n.text))
            out.addAll(tokens(n.contentDescription))
        }
        return out
    }

    private fun keptCount(node: AccessibilityNodeData): Int {
        val formatter = CompactTreeFormatter()
        return flatten(node).count { formatter.shouldKeepNode(it) }
    }

    private fun loadFixture(): AccessibilityNodeData {
        val text =
            this::class.java.getResource("/webview/webview_tree_fixture.json")!!.readText()
        return json.decodeFromString(AccessibilityNodeData.serializer(), text)
    }

    // ── fixture-driven invariants ────────────────────────────────────────────

    @Nested
    @DisplayName("realistic fixture")
    inner class FixtureTests {
        private val input = loadFixture()
        private val output = mergedTree(input)

        @Test
        @DisplayName("emits every input text/desc/url token in the formatter-visible output")
        fun losesNoContent() {
            // before = what MUST survive (incl. URLs); after = what the TSV columns actually emit.
            val before = requiredTokens(input)
            val after = emittedTokens(output)
            val lost = before - after
            assertTrue(lost.isEmpty(), "content tokens dropped by merge: $lost")
        }

        @Test
        @DisplayName("reduces node count by at least 25%")
        fun reducesNodeCount() {
            val before = keptCount(input)
            val after = keptCount(output)
            assertTrue(after < before, "expected fewer kept nodes ($after) than baseline ($before)")
            val reduction = (before - after).toDouble() / before
            assertTrue(reduction >= 0.25, "reduction $reduction below 25% (before=$before after=$after)")
        }

        @Test
        @DisplayName("preserves every interactive node with its id")
        fun preservesInteractiveNodes() {
            val interactiveIn =
                flatten(input)
                    .filter { it.clickable || it.longClickable || it.editable || it.scrollable }
                    .map { it.id }
                    .toSet()
            val idsOut = flatten(output).map { it.id }.toSet()
            assertTrue(
                idsOut.containsAll(interactiveIn),
                "missing interactive node ids: ${interactiveIn - idsOut}",
            )
        }

        @Test
        @DisplayName("annotates headings, list items and images with markdown")
        fun emitsMarkdown() {
            val allText = flatten(output).joinToString("\n") { it.text.orEmpty() }
            assertTrue(allText.contains("# Global Markets Rally"), "missing heading markdown")
            assertTrue(allText.contains("- Team Alpha wins the final"), "missing list-item markdown")
            assertTrue(allText.contains("![Markets chart]"), "missing image markdown")
        }

        @Test
        @DisplayName("leaves native subtree nodes untouched by reference")
        fun nativePassthrough() {
            val nativeIn = flatten(input).first { it.id == "native_toolbar" }
            val nativeOut = flatten(output).first { it.id == "native_toolbar" }
            assertSame(nativeIn, nativeOut, "native node should not be copied")
        }
    }

    // ── per-branch behaviour ─────────────────────────────────────────────────

    @Test
    @DisplayName("returns the same result instance when there are no web nodes")
    fun noWebNodesReturnsSameInstance() {
        val native =
            node(
                "root",
                children =
                    listOf(
                        node("a", text = "Hello"),
                        clickable(node("b", text = "World")),
                    ),
            )
        val input = result(native)
        assertSame(input, merger.merge(input))
    }

    @Test
    @DisplayName("absorbs redundant child text into a clickable without duplicating it")
    fun dedupAbsorbIntoAnchor() {
        val web =
            webArea(
                clickable(
                    node(
                        "link",
                        webRole = "link",
                        desc = "Buy now",
                        children = listOf(node("t", webRole = "staticText", text = "Buy now")),
                    ),
                ),
            )
        val anchor = mergedWeb(web).children.single()
        assertEquals("link", anchor.id)
        assertEquals("Buy now", anchor.text)
        assertTrue(anchor.children.isEmpty(), "redundant child should be absorbed, not kept")
    }

    @Test
    @DisplayName("absorbs non-redundant child content into a clickable")
    fun absorbExtraChildContent() {
        val web =
            webArea(
                clickable(
                    node(
                        "link",
                        webRole = "link",
                        desc = "Title",
                        children = listOf(node("t", webRole = "staticText", text = "Extra detail")),
                    ),
                ),
            )
        val text =
            mergedWeb(web)
                .children
                .single()
                .text
                .orEmpty()
        assertTrue(text.contains("Title"), "lost link name")
        assertTrue(text.contains("Extra detail"), "lost child content")
    }

    @Test
    @DisplayName("annotates a heading with leading '# '")
    fun headingMarkdown() {
        val web = webArea(node("h", webRole = "heading", text = "Hi there"))
        assertTrue(mergedWeb(web).text!!.contains("# Hi there"))
    }

    @Test
    @DisplayName("annotates an image with '![alt](url)'")
    fun imageMarkdown() {
        val image =
            baseNode.copy(
                id = "img",
                webRole = "image",
                contentDescription = "Cat",
                targetUrl = "https://e.example/c.png",
            )
        assertTrue(mergedWeb(webArea(image)).text!!.contains("![Cat](https://e.example/c.png)"))
    }

    @Test
    @DisplayName("annotates a list item with leading '- '")
    fun listItemMarkdown() {
        val web =
            webArea(
                node(
                    "list",
                    webRole = "list",
                    children = listOf(node("li", webRole = "listItem", text = "One")),
                ),
            )
        val merged = mergedWeb(web)
        val allText = (listOf(merged) + merged.children).joinToString("\n") { it.text.orEmpty() }
        assertTrue(allText.contains("- One"), "missing list-item markdown in: $allText")
    }

    @Test
    @DisplayName("annotates a non-interactive link with '[text](url)'")
    fun nonInteractiveLinkMarkdown() {
        val link =
            baseNode.copy(id = "l", webRole = "link", text = "Docs", targetUrl = "https://e.example/d")
        assertTrue(mergedWeb(webArea(link)).text!!.contains("[Docs](https://e.example/d)"))
    }

    @Test
    @DisplayName("never drops single-character content (e.g. a lone digit) during dedup")
    fun keepsSingleCharContent() {
        // Heading "Match result" + child "Match result 3": the digit "3" is a single-char token
        // whose siblings ("match", "result") are already seen — it must NOT be dropped.
        val web =
            webArea(
                node(
                    "article",
                    webRole = "article",
                    children =
                        listOf(
                            node("h", webRole = "heading", text = "Match result"),
                            node("s", webRole = "staticText", text = "Match result 3"),
                        ),
                ),
            )
        val allText = flatten(mergedWeb(web)).joinToString(" ") { it.text.orEmpty() }
        assertTrue(allText.contains("3"), "lone digit content must not be dropped: $allText")
    }

    @Test
    @DisplayName("preserves a link URL even when the link has no accessible name")
    fun nonInteractiveLinkUrlWithoutName() {
        val link = baseNode.copy(id = "l", webRole = "link", targetUrl = "https://e.example/x")
        assertTrue(mergedWeb(webArea(link)).text!!.contains("https://e.example/x"))
    }

    @Test
    @DisplayName("preserves the targetUrl of a CLICKABLE image (named tap target)")
    fun clickableImageKeepsUrl() {
        val image =
            baseNode.copy(
                id = "img",
                webRole = "image",
                contentDescription = "Chart",
                targetUrl = "https://e.example/chart.png",
                clickable = true,
            )
        val anchor = mergedWeb(webArea(image)).children.single()
        assertEquals("img", anchor.id)
        assertTrue(anchor.text!!.contains("https://e.example/chart.png"), "clickable image lost its url")
    }

    @Test
    @DisplayName("preserves the targetUrl of a CLICKABLE named link")
    fun clickableLinkKeepsUrl() {
        val link =
            baseNode.copy(
                id = "lnk",
                webRole = "link",
                contentDescription = "Open report",
                targetUrl = "https://e.example/report",
                clickable = true,
            )
        val anchor = mergedWeb(webArea(link)).children.single()
        val text = anchor.text.orEmpty()
        assertTrue(text.contains("Open report"), "clickable link lost its name")
        assertTrue(text.contains("https://e.example/report"), "clickable link lost its url")
    }

    @Test
    @DisplayName("never drops a non-word glyph (★) whose word tokens are already present")
    fun keepsGlyphContent() {
        // Parent "5 stars" + child "5★": the word token "5" is duplicated, but the ★ glyph is new
        // visible content and must survive.
        val web =
            webArea(
                node(
                    "article",
                    webRole = "article",
                    children =
                        listOf(
                            node("h", webRole = "heading", text = "5 stars"),
                            node("s", webRole = "staticText", text = "5★"),
                        ),
                ),
            )
        val allText = flatten(mergedWeb(web)).joinToString(" ") { it.text.orEmpty() }
        assertTrue(allText.contains("★"), "glyph content must not be dropped: $allText")
    }

    @Test
    @DisplayName("drops an empty structural block, keeping no node and no content")
    fun emptyBlockDropped() {
        val web =
            webArea(
                node(
                    "article",
                    webRole = "article",
                    children = listOf(node("g", webRole = "genericContainer")),
                ),
            )
        val merged = mergedWeb(web)
        assertTrue(merged.children.isEmpty(), "empty block should not be kept")
        assertNull(merged.text, "no content expected")
    }

    @Test
    @DisplayName("never merges two clickables together")
    fun twoClickablesKeptSeparate() {
        val web =
            webArea(
                node(
                    "article",
                    webRole = "article",
                    children =
                        listOf(
                            clickable(node("l1", webRole = "link", desc = "First")),
                            clickable(node("l2", webRole = "link", desc = "Second")),
                        ),
                ),
            )
        val ids = flatten(mergedWeb(web)).map { it.id }
        assertTrue(ids.contains("l1") && ids.contains("l2"), "both tap targets must survive: $ids")
    }

    @Test
    @DisplayName("keeps an anchor's original id and bounds")
    fun anchorKeepsIdAndBounds() {
        val link =
            AccessibilityNodeData(
                id = "link42",
                bounds = BoundsData(10, 20, 30, 40),
                webRole = "link",
                contentDescription = "Open",
                clickable = true,
                enabled = true,
                visible = true,
            )
        val anchor = mergedWeb(webArea(link)).children.single()
        assertEquals("link42", anchor.id)
        assertEquals(BoundsData(10, 20, 30, 40), anchor.bounds)
        assertTrue(anchor.clickable)
    }

    @Test
    @DisplayName("returns scrollable web nodes as preserved anchors")
    fun scrollableIsAnchor() {
        val scroller =
            baseNode.copy(
                id = "scroller",
                webRole = "genericContainer",
                scrollable = true,
                children = listOf(node("t", webRole = "staticText", text = "Inside")),
            )
        val ids = flatten(mergedWeb(webArea(scroller))).map { it.id }
        assertTrue(ids.contains("scroller"), "scrollable node must be preserved")
    }

    @Test
    @DisplayName("keeps a plain web node with labelled actions as an anchor, with its actions")
    fun plainNodeWithActionsIsKeptWithItsActions() {
        val voteBar =
            node("bar", webRole = "genericContainer", text = "349 votes")
                .copy(actions = listOf("Upvote", "Downvote"))
        val kept = flatten(mergedWeb(webArea(voteBar))).single { it.id == "bar" }
        assertEquals(listOf("Upvote", "Downvote"), kept.actions)
        assertEquals("349 votes", kept.text)
    }

    @Test
    @DisplayName("an interactive anchor keeps its actions")
    fun anchorKeepsItsActions() {
        val link = clickable(node("link", webRole = "link", desc = "Open")).copy(actions = listOf("Copy link"))
        val anchor = mergedWeb(webArea(link)).children.single()
        assertEquals(listOf("Copy link"), anchor.actions)
    }

    @Test
    @DisplayName("an empty block with labelled actions is kept, where one without would be dropped")
    fun emptyBlockWithActionsIsKept() {
        val article =
            node(
                "article",
                webRole = "article",
                children = listOf(node("g", webRole = "genericContainer")),
            ).copy(actions = listOf("Save"))
        val kept = flatten(mergedWeb(webArea(article))).single { it.id == "article" }
        assertEquals(listOf("Save"), kept.actions)
    }

    @Nested
    @DisplayName("visibility boundaries")
    inner class VisibilityBoundaryTests {
        private val screen = ScreenInfo(width = 1080, height = 2400, densityDpi = 420, orientation = "portrait")
        private val formatter = CompactTreeFormatter()

        @Test
        @DisplayName("isolates offscreen top and bottom plain text from visible rootWebArea")
        fun isolatesOffscreenTextFromVisibleRoot() {
            val tree =
                node(
                    "webroot",
                    webRole = "rootWebArea",
                    children =
                        listOf(
                            node("top", webRole = "heading", text = "Offscreen Top Heading")
                                .copy(visible = false, bounds = BoundsData(0, 300, 1080, 300)),
                            node("mid", webRole = "staticText", text = "Visible Progress: 4 / 4")
                                .copy(visible = true, bounds = BoundsData(0, 800, 1080, 900)),
                            node("bot", webRole = "staticText", text = "1 / 2")
                                .copy(visible = false, bounds = BoundsData(0, 2400, 1080, 2400)),
                        ),
                ).copy(className = "android.webkit.WebView", visible = true, bounds = BoundsData(0, 300, 1080, 2400))

            val merged = merger.merge(result(tree))
            val root = merged.windows[0].tree

            assertEquals("Visible Progress: 4 / 4", root.text)
            assertEquals(2, root.children.size)
            assertEquals("top", root.children[0].id)
            assertFalse(root.children[0].visible)
            assertEquals(BoundsData(0, 300, 1080, 300), root.children[0].bounds)
            assertEquals("# Offscreen Top Heading", root.children[0].text)
            assertEquals("bot", root.children[1].id)
            assertFalse(root.children[1].visible)
            assertEquals("1 / 2", root.children[1].text)

            val withoutOffscreen =
                formatter.formatMultiWindow(merged, screen, ScreenStateFormatOptions(includeOffscreen = false))
            assertTrue(withoutOffscreen.contains("Visible Progress: 4 / 4"))
            assertFalse(withoutOffscreen.contains("Offscreen Top Heading"))
            assertFalse(withoutOffscreen.contains("1 / 2"))

            val withOffscreen =
                formatter.formatMultiWindow(merged, screen, ScreenStateFormatOptions(includeOffscreen = true))
            assertTrue(withOffscreen.contains("Offscreen Top Heading"))
            assertTrue(withOffscreen.contains("1 / 2"))
            assertTrue(withOffscreen.contains("\toff,ena"))
        }

        @Test
        @DisplayName("does not fold offscreen focusable div into partly visible region")
        fun isolatesOffscreenFocusableDivFromVisibleRegion() {
            val region =
                node(
                    "region",
                    webRole = "region",
                    children =
                        listOf(
                            node("vis", webRole = "staticText", text = "Region Visible Part")
                                .copy(visible = true, bounds = BoundsData(20, 800, 500, 900)),
                            node("focusable_off", webRole = "genericContainer", text = "Region Offscreen Focusable")
                                .copy(focusable = true, visible = false, bounds = BoundsData(20, 2400, 500, 2400)),
                        ),
                ).copy(visible = true, bounds = BoundsData(0, 700, 1080, 2400))

            val merged = merger.merge(result(webArea(region)))
            val mergedRegion = flatten(merged.windows[0].tree).single { it.id == "region" }

            assertEquals("Region Visible Part", mergedRegion.text)
            val offChild = mergedRegion.children.single()
            assertEquals("focusable_off", offChild.id)
            assertFalse(offChild.visible)
            assertEquals("Region Offscreen Focusable", offChild.text)

            val formatted =
                formatter.formatMultiWindow(merged, screen, ScreenStateFormatOptions(includeOffscreen = false))
            assertTrue(formatted.contains("Region Visible Part"))
            assertFalse(formatted.contains("Region Offscreen Focusable"))
        }

        @Test
        @DisplayName("collapses contiguous offscreen plain siblings and separates non-contiguous runs")
        fun collapsesContiguousOffscreenRuns() {
            val web =
                webArea(
                    node("off1", webRole = "heading", text = "Top One")
                        .copy(visible = false, bounds = BoundsData(0, 100, 100, 100)),
                    node("off2", webRole = "staticText", text = "Top Two")
                        .copy(visible = false, bounds = BoundsData(0, 100, 200, 100)),
                    clickable(node("btn", webRole = "button", text = "Middle Action"))
                        .copy(visible = true, bounds = BoundsData(0, 800, 300, 900)),
                    node("off3", webRole = "staticText", text = "Bottom One")
                        .copy(visible = false, bounds = BoundsData(0, 2400, 100, 2400)),
                )

            val mergedRoot = mergedWeb(web)
            assertNull(mergedRoot.text)
            assertEquals(listOf("off1", "btn", "off3"), mergedRoot.children.map { it.id })
            assertEquals("# Top One Top Two", mergedRoot.children[0].text)
            assertFalse(mergedRoot.children[0].visible)
            assertEquals(BoundsData(0, 100, 100, 100), mergedRoot.children[0].bounds)
            assertEquals("Middle Action", mergedRoot.children[1].text)
            assertTrue(mergedRoot.children[1].visible)
            assertEquals("Bottom One", mergedRoot.children[2].text)
            assertFalse(mergedRoot.children[2].visible)
        }

        @Test
        @DisplayName("drops empty visible block whose only text is offscreen")
        fun dropsEmptyVisibleBlockWithOnlyOffscreenChild() {
            val article =
                node(
                    "article",
                    webRole = "article",
                    children =
                        listOf(
                            node("off_p", webRole = "staticText", text = "Hidden Article Text")
                                .copy(visible = false, bounds = BoundsData(0, 2400, 400, 2400)),
                        ),
                ).copy(visible = true)

            val mergedRoot = mergedWeb(webArea(article))
            assertNull(mergedRoot.text)
            val kept = mergedRoot.children.single()
            assertEquals("off_p", kept.id)
            assertFalse(kept.visible)
            assertEquals("Hidden Article Text", kept.text)
        }

        @Test
        @DisplayName("does not bury visible plain descendant inside an offscreen block")
        fun doesNotBuryVisibleTextInsideOffscreenBlock() {
            val offBlock =
                node(
                    "off_block",
                    webRole = "region",
                    text = "Offscreen Header",
                    children =
                        listOf(
                            node("vis_fixed", webRole = "staticText", text = "Pinned Visible Text")
                                .copy(visible = true, bounds = BoundsData(0, 100, 400, 180)),
                        ),
                ).copy(visible = false, bounds = BoundsData(0, 2400, 1080, 2400))

            val merged = merger.merge(result(webArea(offBlock)))
            val mergedOffBlock = flatten(merged.windows[0].tree).single { it.id == "off_block" }
            assertEquals("Offscreen Header", mergedOffBlock.text)
            val visChild = mergedOffBlock.children.single()
            assertEquals("vis_fixed", visChild.id)
            assertTrue(visChild.visible)
            assertEquals("Pinned Visible Text", visChild.text)

            val withoutOffscreen =
                formatter.formatMultiWindow(merged, screen, ScreenStateFormatOptions(includeOffscreen = false))
            assertTrue(withoutOffscreen.contains("Pinned Visible Text"))
            assertFalse(withoutOffscreen.contains("Offscreen Header"))
        }

        @Test
        @DisplayName("keeps visible plain siblings inside an offscreen parent separate with original bounds")
        fun keepsVisibleSiblingsSeparateUnderOffscreenParent() {
            val fixed1 =
                node("fixed_1", webRole = "paragraph", text = "Fixed Line 1")
                    .copy(visible = true, bounds = BoundsData(0, 100, 1080, 160))
            val fixed2 =
                node("fixed_2", webRole = "paragraph", text = "Fixed Line 2")
                    .copy(visible = true, bounds = BoundsData(0, 200, 1080, 260))
            val fixed3 =
                node("fixed_3", webRole = "paragraph", text = "Fixed Line 3")
                    .copy(visible = true, bounds = BoundsData(0, 300, 1080, 360))
            val offParent =
                node("off_div", webRole = "genericContainer", children = listOf(fixed1, fixed2, fixed3))
                    .copy(visible = false, bounds = BoundsData(0, 2400, 1080, 2400))

            val mergedRoot = mergedWeb(webArea(offParent))

            assertEquals(listOf("fixed_1", "fixed_2", "fixed_3"), mergedRoot.children.map { it.id })
            assertEquals(BoundsData(0, 100, 1080, 160), mergedRoot.children[0].bounds)
            assertEquals(BoundsData(0, 200, 1080, 260), mergedRoot.children[1].bounds)
            assertEquals(BoundsData(0, 300, 1080, 360), mergedRoot.children[2].bounds)
            assertEquals(listOf("Fixed Line 1", "Fixed Line 2", "Fixed Line 3"), mergedRoot.children.map { it.text })
            assertTrue(mergedRoot.children.all { it.visible })
        }

        @Test
        @DisplayName("skips redundant offscreen child text already covered by visible anchor name")
        fun skipsRedundantOffscreenChildUnderVisibleAnchor() {
            val web =
                webArea(
                    clickable(
                        node(
                            "link",
                            webRole = "link",
                            desc = "Buy now",
                            children =
                                listOf(
                                    node("dup_off", webRole = "staticText", text = "Buy now")
                                        .copy(visible = false, bounds = BoundsData(0, 2400, 200, 2400)),
                                ),
                        ).copy(visible = true),
                    ),
                )

            val anchor = mergedWeb(web).children.single()

            assertEquals("link", anchor.id)
            assertEquals("Buy now", anchor.text)
            assertTrue(anchor.children.isEmpty(), "redundant offscreen text should not create an off child")
        }

        @Test
        @DisplayName("keeps non-redundant offscreen child under visible anchor as off row")
        fun keepsNonRedundantOffscreenChildUnderVisibleAnchor() {
            val web =
                webArea(
                    clickable(
                        node(
                            "link",
                            webRole = "link",
                            desc = "Buy now",
                            children =
                                listOf(
                                    node("dup_off", webRole = "staticText", text = "Buy now")
                                        .copy(visible = false, bounds = BoundsData(0, 2400, 200, 2400)),
                                    node("extra_off", webRole = "staticText", text = "Limited offer")
                                        .copy(visible = false, bounds = BoundsData(0, 2400, 400, 2400)),
                                ),
                        ).copy(visible = true),
                    ),
                )

            val anchor = mergedWeb(web).children.single()

            assertEquals("Buy now", anchor.text)
            val offChild = anchor.children.single()
            assertEquals("extra_off", offChild.id)
            assertFalse(offChild.visible)
            assertEquals("Limited offer", offChild.text)
        }

        @Test
        @DisplayName("keeps offscreen plain node with both text and kept descendants as wrapper node")
        fun keepsOffscreenPlainNodeWithTextAndKeptDescendants() {
            val offLink =
                clickable(node("off_link", webRole = "link", desc = "Hidden link"))
                    .copy(visible = false, bounds = BoundsData(0, 2400, 300, 2400))
            val offContainer =
                node(
                    "off_container",
                    webRole = "genericContainer",
                    children =
                        listOf(
                            node("off_text", webRole = "staticText", text = "Offscreen caption")
                                .copy(visible = false, bounds = BoundsData(0, 2400, 400, 2400)),
                            offLink,
                        ),
                ).copy(visible = false, bounds = BoundsData(0, 2400, 500, 2400))

            val mergedRoot = mergedWeb(webArea(offContainer))

            val wrapper = mergedRoot.children.single()
            assertEquals("off_container", wrapper.id)
            assertFalse(wrapper.visible)
            assertEquals("Offscreen caption", wrapper.text)
            assertEquals(listOf("off_link"), wrapper.children.map { it.id })
        }

        @Test
        @DisplayName("keeps visible plain children separate when rootWebArea is offscreen")
        fun keepsVisibleChildrenSeparateUnderOffscreenWebRoot() {
            val tree =
                node(
                    "webroot",
                    webRole = "rootWebArea",
                    children =
                        listOf(
                            node("off_h", webRole = "heading", text = "Offscreen Root Heading")
                                .copy(visible = false, bounds = BoundsData(0, 2400, 1080, 2400)),
                            node("vis_1", webRole = "paragraph", text = "Sticky Bar")
                                .copy(visible = true, bounds = BoundsData(0, 0, 1080, 100)),
                            node("vis_2", webRole = "paragraph", text = "Floating Badge")
                                .copy(visible = true, bounds = BoundsData(900, 2000, 1050, 2100)),
                        ),
                ).copy(className = "android.webkit.WebView", visible = false, bounds = BoundsData(0, 2400, 1080, 2400))

            val merged = merger.merge(result(tree))
            val root = merged.windows[0].tree

            assertFalse(root.visible)
            assertEquals("# Offscreen Root Heading", root.text)
            assertEquals(listOf("vis_1", "vis_2"), root.children.map { it.id })
            assertTrue(root.children.all { it.visible })
            assertEquals(BoundsData(0, 0, 1080, 100), root.children[0].bounds)
            assertEquals(BoundsData(900, 2000, 1050, 2100), root.children[1].bounds)

            val withoutOffscreen =
                formatter.formatMultiWindow(merged, screen, ScreenStateFormatOptions(includeOffscreen = false))
            assertFalse(withoutOffscreen.contains("Offscreen Root Heading"))
            assertTrue(withoutOffscreen.contains("Sticky Bar"))
            assertTrue(withoutOffscreen.contains("Floating Badge"))
        }

        @Test
        @DisplayName("preserves fixture invariants and unique ids under mixed visibility")
        fun preservesFixtureInvariantsWithMixedVisibility() {
            var index = 0

            fun toggleWebVisibility(n: AccessibilityNodeData): AccessibilityNodeData {
                val updatedVisible =
                    if (n.webRole != null && n.webRole != "rootWebArea") {
                        index++ % 2 == 0
                    } else {
                        n.visible
                    }
                return n.copy(
                    visible = updatedVisible,
                    children = n.children.map(::toggleWebVisibility),
                )
            }

            val mixedInput = toggleWebVisibility(loadFixture())
            val mixedResult = merger.merge(result(mixedInput))
            val mixedOutput = mixedResult.windows[0].tree
            val flatOut = flatten(mixedOutput)

            val lost = requiredTokens(mixedInput) - emittedTokens(mixedOutput)
            assertTrue(lost.isEmpty(), "content tokens dropped in mixed-visibility merge: $lost")

            val interactiveIn =
                flatten(mixedInput)
                    .filter { it.clickable || it.longClickable || it.editable || it.scrollable }
                    .map { it.id }
                    .toSet()
            val idsOut = flatOut.map { it.id }
            assertTrue(idsOut.containsAll(interactiveIn), "missing interactive ids: ${interactiveIn - idsOut.toSet()}")
            assertEquals(idsOut.size, idsOut.toSet().size, "duplicate node ids in output: $idsOut")

            val onTokens = HashSet<String>()
            val offTokens = HashSet<String>()
            for (n in flatten(mixedInput)) {
                val target = if (n.visible) onTokens else offTokens
                target.addAll(tokens(n.text))
                target.addAll(tokens(n.contentDescription))
                if (n.webRole == "image" || n.webRole == "link") target.addAll(tokens(n.targetUrl))
            }
            for (n in flatOut) {
                val rowTokens = tokens(n.text) + tokens(n.contentDescription) - markdownGlyphs
                val leaked = rowTokens - if (n.visible) onTokens else offTokens
                assertTrue(
                    leaked.isEmpty(),
                    "${n.id} (visible=${n.visible}) holds text of the other visibility: $leaked",
                )
            }
        }

        @Test
        @DisplayName("keeps visible text drawn outside its row's box as its own row")
        fun keepsTextOutsideRowBoxAsOwnRow() {
            // Arrange
            val banner =
                node("banner", webRole = "genericContainer", text = "Call Jane Doe")
                    .copy(bounds = BoundsData(32, 160, 688, 260))
            val row =
                node("row_1", webRole = "staticText", text = "Row one")
                    .copy(bounds = BoundsData(32, 1100, 688, 1200))
            val scroller =
                node("scroller", webRole = "genericContainer", children = listOf(banner, row))
                    .copy(scrollable = true, bounds = BoundsData(32, 1064, 688, 1504))
            val tree =
                node("webroot", webRole = "rootWebArea", children = listOf(scroller))
                    .copy(bounds = BoundsData(0, 0, 1080, 2400))

            // Act
            val mergedScroller = flatten(mergedTree(tree)).single { it.id == "scroller" }

            // Assert
            assertEquals("Row one", mergedScroller.text)
            val bannerRow = mergedScroller.children.single()
            assertEquals("banner", bannerRow.id)
            assertEquals("Call Jane Doe", bannerRow.text)
            assertEquals(BoundsData(32, 160, 688, 260), bannerRow.bounds)
            assertTrue(bannerRow.visible)
        }

        @Test
        @DisplayName("keeps visible text drawn apart from its row's box as its own row even when the row holds it")
        fun keepsTextApartFromRowBoxAsOwnRowWhenRowHoldsIt() {
            // Arrange
            val banner =
                node("banner", webRole = "staticText", text = "Jane Doe")
                    .copy(bounds = BoundsData(32, 160, 688, 260))
            val row =
                node("row_1", webRole = "staticText", text = "Row one Jane Doe")
                    .copy(bounds = BoundsData(32, 1100, 688, 1200))
            val scroller =
                node("scroller", webRole = "genericContainer", children = listOf(banner, row))
                    .copy(scrollable = true, bounds = BoundsData(32, 1064, 688, 1504))

            // Act
            val mergedScroller = flatten(mergedWeb(webArea(scroller))).single { it.id == "scroller" }

            // Assert
            assertEquals("Row one Jane Doe", mergedScroller.text)
            val bannerRow = mergedScroller.children.single()
            assertEquals("banner", bannerRow.id)
            assertEquals("Jane Doe", bannerRow.text)
            assertEquals(BoundsData(32, 160, 688, 260), bannerRow.bounds)
        }

        @Test
        @DisplayName("keeps visible text that spills past its row's edge as its own row")
        fun keepsTextSpillingPastRowEdgeAsOwnRow() {
            // Arrange
            val label =
                node("label", webRole = "staticText", text = "Spilled label")
                    .copy(bounds = BoundsData(402, 626, 614, 666))
            val toolbar =
                node("toolbar", webRole = "region", text = "Tools", children = listOf(label))
                    .copy(bounds = BoundsData(0, 580, 448, 670))

            // Act
            val mergedToolbar = flatten(mergedWeb(webArea(toolbar))).single { it.id == "toolbar" }

            // Assert
            assertEquals("Tools", mergedToolbar.text)
            val labelRow = mergedToolbar.children.single()
            assertEquals("label", labelRow.id)
            assertEquals("Spilled label", labelRow.text)
            assertEquals(BoundsData(402, 626, 614, 666), labelRow.bounds)
            assertTrue(labelRow.visible)
        }

        @Test
        @DisplayName("drops visible text outside its row's box that the row already holds, ending an offscreen run")
        fun dropsTextOutsideRowBoxHeldByRow() {
            // Arrange
            val link =
                clickable(
                    node(
                        "link",
                        webRole = "link",
                        desc = "Download PDF",
                        children =
                            listOf(
                                node("off_above", webRole = "staticText", text = "Earlier offscreen")
                                    .copy(visible = false, bounds = BoundsData(360, 192, 448, 192)),
                                node("label", webRole = "staticText", text = "Download PDF")
                                    .copy(bounds = BoundsData(402, 626, 614, 666)),
                                node("off_below", webRole = "staticText", text = "Later offscreen")
                                    .copy(visible = false, bounds = BoundsData(360, 1504, 448, 1504)),
                            ),
                    ),
                ).copy(bounds = BoundsData(360, 580, 448, 670))

            // Act
            val anchor = mergedWeb(webArea(link)).children.single()

            // Assert
            assertEquals("link", anchor.id)
            assertEquals("Download PDF", anchor.text)
            assertEquals(listOf("off_above", "off_below"), anchor.children.map { it.id })
            assertTrue(anchor.children.none { it.visible })
        }

        @Test
        @DisplayName("keeps visible text outside a visible wrapper under an offscreen parent as its own row")
        fun keepsTextOutsideVisibleWrapperUnderOffscreenParentAsOwnRow() {
            // Arrange
            val line2 =
                node("line_2", webRole = "staticText", text = "Fixed Line 2")
                    .copy(bounds = BoundsData(0, 200, 1080, 260))
            val wrapper =
                node("wrapper", webRole = "paragraph", text = "Fixed Line 1", children = listOf(line2))
                    .copy(bounds = BoundsData(0, 100, 1080, 160))
            val offParent =
                node("off_div", webRole = "genericContainer", children = listOf(wrapper))
                    .copy(visible = false, bounds = BoundsData(0, 2400, 1080, 2400))

            // Act
            val flatOut = flatten(mergedWeb(webArea(offParent)))

            // Assert
            val wrapperRow = flatOut.single { it.id == "wrapper" }
            assertEquals("Fixed Line 1", wrapperRow.text)
            assertEquals(BoundsData(0, 100, 1080, 160), wrapperRow.bounds)
            val line2Row = flatOut.single { it.id == "line_2" }
            assertEquals("Fixed Line 2", line2Row.text)
            assertEquals(BoundsData(0, 200, 1080, 260), line2Row.bounds)
            assertTrue(line2Row.visible)
        }

        @Test
        @DisplayName("folds offscreen text into an offscreen parent wherever its bounds lie")
        fun foldsOffscreenTextIntoOffscreenParentIgnoringBounds() {
            // Arrange
            val offBlock =
                node(
                    "off_block",
                    webRole = "region",
                    text = "Offscreen Header",
                    children =
                        listOf(
                            node("off_body", webRole = "staticText", text = "Offscreen Body")
                                .copy(visible = false, bounds = BoundsData(0, 0, 1080, 0)),
                        ),
                ).copy(visible = false, bounds = BoundsData(0, 2400, 1080, 2400))

            // Act
            val mergedOffBlock = flatten(mergedWeb(webArea(offBlock))).single { it.id == "off_block" }

            // Assert
            assertEquals("Offscreen Header Offscreen Body", mergedOffBlock.text)
            assertTrue(mergedOffBlock.children.isEmpty())
        }

        @Test
        @DisplayName("ends an offscreen run at a visible child that adds no content")
        fun endsOffscreenRunAtVisibleEmptyChild() {
            // Arrange
            val web =
                webArea(
                    node("above", webRole = "staticText", text = "Above the screen")
                        .copy(visible = false, bounds = BoundsData(0, 0, 1080, 0)),
                    node("img", webRole = "image"),
                    node("below", webRole = "staticText", text = "Below the screen")
                        .copy(visible = false, bounds = BoundsData(0, 2400, 1080, 2400)),
                )

            // Act
            val mergedRoot = mergedWeb(web)

            // Assert
            assertEquals(listOf("above", "below"), mergedRoot.children.map { it.id })
            assertEquals("Above the screen", mergedRoot.children[0].text)
            assertEquals("Below the screen", mergedRoot.children[1].text)
            assertTrue(mergedRoot.children.none { it.visible })
        }

        @Test
        @DisplayName("skips offscreen text already held by the parent's folded text, whatever the child order")
        fun skipsOffscreenTextHeldByFoldedText() {
            // Arrange
            val web =
                webArea(
                    clickable(
                        node(
                            "link",
                            webRole = "link",
                            desc = "Buy",
                            children =
                                listOf(
                                    node("dup_off", webRole = "staticText", text = "Buy now")
                                        .copy(visible = false, bounds = BoundsData(0, 2400, 200, 2400)),
                                    node("now", webRole = "staticText", text = "now"),
                                ),
                        ),
                    ),
                )

            // Act
            val anchor = mergedWeb(web).children.single()

            // Assert
            assertEquals("link", anchor.id)
            assertEquals("Buy now", anchor.text)
            assertTrue(anchor.children.isEmpty(), "offscreen text held by the anchor's text should not get a row")
        }
    }

    // ── small-tree helpers ───────────────────────────────────────────────────

    /** Wraps [children] under a rootWebArea web entry, itself under a native host. */
    private fun webArea(vararg children: AccessibilityNodeData): AccessibilityNodeData =
        node(
            "host",
            children =
                listOf(
                    node("webroot", webRole = "rootWebArea", children = children.toList()),
                ),
        )

    /** Merges [tree] and returns the collapsed rootWebArea node. */
    private fun mergedWeb(tree: AccessibilityNodeData): AccessibilityNodeData {
        val merged = mergedTree(tree)
        return flatten(merged).first { it.id == "webroot" }
    }
}
