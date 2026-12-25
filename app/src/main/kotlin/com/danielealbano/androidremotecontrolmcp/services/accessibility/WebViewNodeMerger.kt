package com.danielealbano.androidremotecontrolmcp.services.accessibility

import javax.inject.Inject

/**
 * Collapses Chromium WebView accessibility subtrees into a far smaller tree WITHOUT losing any
 * text content or any interactive (tap) target.
 *
 * WebViews expose one accessibility node per DOM element, which explodes the node count on
 * content-heavy pages (a single article list can be thousands of nodes). Chrome and the Android
 * System WebView populate [AccessibilityNodeData.webRole] (the Chromium DOM role) on every web
 * node, which lets us scope this collapsing strictly to web content — native and Compose subtrees
 * (where `webRole` is null) are returned untouched, by reference.
 *
 * ## Algorithm (single bottom-up pass = fixpoint)
 *
 * Within a web subtree, each node is classified and processed after its children:
 * - **Anchor** — an interactive node (clickable / long-clickable / editable / scrollable / with
 *   labelled actions). Always kept (it is a tap target, or its actions are performed on it). Its
 *   text becomes its accessible name plus the content its children fold into it (see below) that
 *   the name does not already hold. Keeps its original id and bounds, so element actions still
 *   resolve it.
 * - **Block** — a semantic block role ([BLOCK_ROLES]: article, listItem, section, figure, …).
 *   Kept when it carries any content: its own plus what its children fold into it. Empty blocks
 *   are dropped and their kept descendants bubble up.
 * - **Plain** — everything else (staticText, heading, image, paragraph, genericContainer, …).
 *   Removed: its own content plus what its children fold into it bubbles up (as markdown) to its
 *   parent, and its kept descendants move up too.
 *
 * A child's content folds into its parent only when both are on screen and the child lies inside
 * the parent's bounds, or when both are off screen. Under an on-screen parent, content whose tokens
 * the parent's text already holds is dropped when the child is off screen or overlaps the parent's
 * bounds, and consecutive off-screen children with content and no kept descendants are joined into
 * one `off` node with the first child's id and bounds, a run that any on-screen child ends. Any
 * other child with content stays its own node with its own id and bounds. So the `on`/`off` flag of
 * every node, and the bounds of every on-screen node, describe the text it holds: Privacy Mode masks
 * the screenshot by node bounds, and an agent taps them.
 *
 * ## Markdown annotation
 *
 * Non-interactive content is annotated with minimal markdown so structure survives the collapse:
 * `# ` for headings, `- ` for list items, `![alt](url)` for images, `[text](url)` for links. This
 * is intentionally NOT a full HTML→Markdown conversion.
 *
 * ## Invariants (verified by tests)
 * - **No text is ever dropped**: every text/contentDescription token (and every image URL) present
 *   in the input survives somewhere in the output.
 * - **No two interactive nodes are merged together**: every tap target keeps its own node.
 * - Native / Compose subtrees are returned unchanged (same instances).
 *
 * This shapes what `get_screen_state` shows, and the tools that must agree with it (the Privacy
 * Mode masks of node screenshots, the action labels of node actions) run it too. The node cache used
 * by element/action tools is populated separately from the original (un-merged) tree, and merged
 * anchors keep their original ids, so taps and look-ups are unaffected.
 */
class WebViewNodeMerger
    @Inject
    constructor() {
        /**
         * Returns a copy of [result] with every Chromium WebView subtree collapsed. Windows and
         * native subtrees with no web nodes are returned by reference (no allocation).
         */
        fun merge(result: MultiWindowResult): MultiWindowResult {
            val windows = result.windows
            var changed = false
            val newWindows =
                windows.map { window ->
                    val newTree = transform(window.tree)
                    if (newTree !== window.tree) {
                        changed = true
                        window.copy(tree = newTree)
                    } else {
                        window
                    }
                }
            return if (changed) result.copy(windows = newWindows) else result
        }

        /**
         * Walks the native tree until a web-area entry node ([AccessibilityNodeData.webRole] set on a
         * node whose ancestors are native) is reached, then collapses that subtree via [mergeWebArea].
         * Native nodes are rebuilt only along paths that actually contain a web area; subtrees with no
         * web content are returned by reference.
         */
        private fun transform(node: AccessibilityNodeData): AccessibilityNodeData {
            if (node.webRole != null) {
                return mergeWebArea(node)
            }
            // Rebuild native nodes only when a descendant web area was actually collapsed; otherwise
            // return the same instance (an empty child list maps to no change automatically).
            var changed = false
            val newChildren =
                node.children.map { child ->
                    val newChild = transform(child)
                    if (newChild !== child) changed = true
                    newChild
                }
            return if (changed) node.copy(children = newChildren) else node
        }

        /**
         * Collapses the web subtree rooted at [webRoot]. The root is retained as the container for the
         * web area (preserving its position, id and bounds in the overall tree); its kept descendants
         * become its children, and its own content plus the content its children fold into it
         * ([foldsInto]) becomes its text.
         */
        private fun mergeWebArea(webRoot: AccessibilityNodeData): AccessibilityNodeData {
            val ownText = ownContent(webRoot)
            val summary = collectChildren(webRoot, ownText)
            val containerText = dedupJoin(listOf(ownText) + summary.foldedMarkdown)
            return webRoot.copy(
                text = containerText.ifEmpty { null },
                contentDescription = null,
                children = summary.kept,
            )
        }

        /**
         * Result of collapsing one subtree: the kept nodes to attach to the nearest kept ancestor
         * (each a fully-collapsed subtree), plus any markdown content that must bubble further up.
         */
        private data class WalkOut(
            val kept: List<AccessibilityNodeData>,
            val looseMarkdown: String,
        )

        /**
         * Result of collapsing the children of one node: the nodes to attach under it, in order, and
         * the children's content that folds into its own text.
         */
        private data class ChildSummary(
            val kept: List<AccessibilityNodeData>,
            val foldedMarkdown: List<String>,
        )

        /**
         * Collapses the children of [parent], whose own content is [ownText], and places their
         * content:
         * - content that folds into [parent] ([foldsInto]) is returned for [parent]'s text;
         * - under an on-screen parent, content whose tokens [parent]'s text (its own plus all the
         *   folded content) already holds is dropped when the child is off screen or overlaps
         *   [parent]'s bounds, and consecutive off-screen children with no kept descendants are joined
         *   into one `off` node with the first child's id and bounds, a run that any on-screen child
         *   ends;
         * - any other child with content stays its own node, holding its content and its kept
         *   descendants.
         */
        private fun collectChildren(
            parent: AccessibilityNodeData,
            ownText: String,
        ): ChildSummary {
            val walked = parent.children.map { it to walk(it) }
            val foldedMarkdown =
                walked
                    .filter { (child, out) -> out.looseMarkdown.isNotEmpty() && foldsInto(parent, child) }
                    .map { (_, out) -> out.looseMarkdown }
            val parentTokens by lazy { (listOf(ownText) + foldedMarkdown).flatMapTo(HashSet()) { tokens(it) } }
            val kept = KeptNodes()
            for ((child, out) in walked) {
                val markdown = out.looseMarkdown
                val offscreenUnderVisible = parent.visible && !child.visible
                val droppable = offscreenUnderVisible || (parent.visible && overlaps(parent, child))
                when {
                    markdown.isEmpty() || foldsInto(parent, child) -> {
                        kept.add(out.kept, endsRun = child.visible)
                    }

                    droppable && isCovered(markdown, parentTokens) -> {
                        kept.add(out.kept, endsRun = child.visible)
                    }

                    offscreenUnderVisible && out.kept.isEmpty() -> {
                        kept.extendRun(child, markdown)
                    }

                    else -> {
                        val row = child.copy(text = markdown, contentDescription = null, children = out.kept)
                        kept.add(listOf(row), endsRun = true)
                    }
                }
            }
            return ChildSummary(kept.finish(), foldedMarkdown)
        }

        /**
         * The nodes kept under one parent, in order. Consecutive off-screen children placed with
         * [extendRun] become one node with the first child's id and bounds and their joined content,
         * a run that ends when other nodes are added or when [add] is told to end it.
         */
        private inner class KeptNodes {
            private val nodes = ArrayList<AccessibilityNodeData>()
            private var runSource: AccessibilityNodeData? = null
            private val runParts = ArrayList<String>()

            /** Adds [kept] after ending the current run, if [endsRun] or if [kept] is not empty. */
            fun add(
                kept: List<AccessibilityNodeData>,
                endsRun: Boolean,
            ) {
                if (endsRun || kept.isNotEmpty()) endRun()
                nodes.addAll(kept)
            }

            /** Adds [markdown] of the off-screen [child] to the current run, starting one at [child] if none. */
            fun extendRun(
                child: AccessibilityNodeData,
                markdown: String,
            ) {
                if (runSource == null) runSource = child
                runParts.add(markdown)
            }

            /** Ends the current run and returns all the nodes. */
            fun finish(): List<AccessibilityNodeData> {
                endRun()
                return nodes
            }

            private fun endRun() {
                val source = runSource ?: return
                nodes.add(source.copy(text = dedupJoin(runParts), contentDescription = null, children = emptyList()))
                runSource = null
                runParts.clear()
            }
        }

        /** Whether every token of [markdown] is already in [parentTokens]. */
        private fun isCovered(
            markdown: String,
            parentTokens: Set<String>,
        ): Boolean {
            val childTokens = tokens(markdown)
            return childTokens.isNotEmpty() && parentTokens.containsAll(childTokens)
        }

        private fun walk(node: AccessibilityNodeData): WalkOut {
            val interactive = isInteractive(node)
            // Use the role-aware ownContent so an image/link tap target keeps its targetUrl
            // (the TSV output carries no URL column, so a plain name would lose it entirely);
            // fall back to the plain name for other interactive roles.
            val ownText = if (interactive) ownContent(node).ifEmpty { rawContent(node) } else ownContent(node)
            val summary = collectChildren(node, ownText)

            return when {
                interactive -> {
                    val text = dedupJoin(listOf(ownText) + summary.foldedMarkdown)
                    val anchor =
                        node.copy(
                            text = text.ifEmpty { null },
                            contentDescription = null,
                            children = summary.kept,
                        )
                    WalkOut(listOf(anchor), "")
                }

                node.webRole in BLOCK_ROLES -> {
                    val text = dedupJoin(listOf(ownText) + summary.foldedMarkdown)
                    if (text.isEmpty()) {
                        // Empty structural block: drop it, pass its kept descendants upward.
                        WalkOut(summary.kept, "")
                    } else {
                        val block =
                            node.copy(
                                text = text,
                                contentDescription = null,
                                children = summary.kept,
                            )
                        WalkOut(listOf(block), "")
                    }
                }

                else -> {
                    // Plain node: remove it; bubble its content up and re-parent its kept descendants.
                    val text = dedupJoin(listOf(ownText) + summary.foldedMarkdown)
                    WalkOut(summary.kept, text)
                }
            }
        }

        /**
         * Whether a node must be preserved as its own node: a tap target, or a node whose labelled
         * actions are performed on it.
         */
        private fun isInteractive(node: AccessibilityNodeData): Boolean =
            node.clickable || node.longClickable || node.editable || node.scrollable || node.actions.isNotEmpty()

        /**
         * The node's own text/contentDescription, combined so neither is ever dropped (with redundant
         * token-subset duplicates removed). No markdown decoration — used for interactive accessible
         * names and as the raw basis for [ownContent].
         */
        private fun rawContent(node: AccessibilityNodeData): String =
            dedupJoin(listOf(node.text.orEmpty().trim(), node.contentDescription.orEmpty().trim()))

        /**
         * The node's own content as minimal markdown, based on its [AccessibilityNodeData.webRole].
         * Always preserves every text/contentDescription token; adds the URL for images and links.
         */
        private fun ownContent(node: AccessibilityNodeData): String {
            val base = rawContent(node)
            val url = node.targetUrl.orEmpty().trim()
            return when (node.webRole) {
                ROLE_IMAGE -> if (base.isNotEmpty() || url.isNotEmpty()) "![$base]($url)" else ""
                ROLE_HEADING -> if (base.isNotEmpty()) "# $base" else ""
                ROLE_LIST_ITEM -> if (base.isNotEmpty()) "- $base" else ""
                ROLE_LINK -> if (url.isNotEmpty()) "[$base]($url)" else base
                else -> base
            }
        }

        /**
         * Joins non-empty [parts] with spaces, skipping any part whose tokens are already entirely
         * present in earlier parts (Chromium frequently duplicates child text onto a parent's
         * accessible name). A part is dropped ONLY when every one of its tokens — including
         * single-character tokens such as digits — is already present, so it can never discard new
         * content (the worst case is keeping a near-duplicate, never losing text).
         */
        private fun dedupJoin(parts: List<String>): String {
            val seen = HashSet<String>()
            val out = ArrayList<String>()
            for (part in parts) {
                if (part.isEmpty()) continue
                val partTokens = tokens(part)
                val isNewContent = partTokens.isEmpty() || !seen.containsAll(partTokens)
                if (isNewContent) {
                    seen.addAll(partTokens)
                    out.add(part)
                }
            }
            return out.joinToString(" ").trim()
        }

        /**
         * Lowercased content tokens used for redundancy detection. A token is either a word/url run
         * (`[\w/.:-]+`, so URLs and markdown stay intact while `![ ]( )#` act as separators) OR any
         * other single non-whitespace glyph (`+`, `%`, `$`, `★`, emoji, …). Including those glyphs —
         * and single-character word tokens like a lone digit — ensures [dedupJoin] can NEVER hide
         * visible content from its subset check and silently drop it.
         */
        private fun tokens(text: String): Set<String> =
            TOKEN_REGEX
                .findAll(text.lowercase())
                .map { it.value }
                .toSet()

        companion object {
            private const val ROLE_IMAGE = "image"
            private const val ROLE_HEADING = "heading"
            private const val ROLE_LIST_ITEM = "listItem"
            private const val ROLE_LINK = "link"

            /** Chromium DOM roles treated as content blocks: kept (when non-empty) to preserve structure. */
            private val BLOCK_ROLES =
                setOf(
                    "article",
                    "listItem",
                    "list",
                    "region",
                    "section",
                    "sectionWithoutName",
                    "navigation",
                    "header",
                    "footer",
                    "main",
                    "complementary",
                    "banner",
                    "figure",
                    "figcaption",
                )

            private val TOKEN_REGEX = Regex("[\\w/.:-]+|\\S")

            /**
             * Whether [child]'s content merges into [parent]'s text: both are on screen and [child] lies
             * inside [parent]'s bounds, or both are off screen (an off-screen node is not drawn: its bounds
             * are clamped to the viewport edge or lie where the clipped content would be, so they do not
             * say where any text is drawn).
             */
            private fun foldsInto(
                parent: AccessibilityNodeData,
                child: AccessibilityNodeData,
            ): Boolean {
                if (child.visible != parent.visible) return false
                val outer = parent.bounds
                val inner = child.bounds
                return !parent.visible ||
                    (
                        inner.left >= outer.left &&
                            inner.top >= outer.top &&
                            inner.right <= outer.right &&
                            inner.bottom <= outer.bottom
                    )
            }

            /** Whether [child]'s bounds share a non-empty area with [parent]'s bounds. */
            private fun overlaps(
                parent: AccessibilityNodeData,
                child: AccessibilityNodeData,
            ): Boolean {
                val outer = parent.bounds
                val inner = child.bounds
                return maxOf(outer.left, inner.left) < minOf(outer.right, inner.right) &&
                    maxOf(outer.top, inner.top) < minOf(outer.bottom, inner.bottom)
            }
        }
    }
