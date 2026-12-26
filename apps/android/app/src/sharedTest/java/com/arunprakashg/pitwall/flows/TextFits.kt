package com.arunprakashg.pitwall.flows

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/** No line of text inside [tag] is cut off, runs past its sides, or breaks inside a word. Needs GraphicsMode.NATIVE, for real text widths. */
fun ComposeTestRule.assertTextFits(tag: String, atLeast: Int) {
    val screen = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
    val texts = onAllNodes(
        hasAnyAncestor(hasTestTag(tag)).and(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)),
        useUnmergedTree = true,
    ).fetchSemanticsNodes()
    assertTrue("found the text in $tag", texts.size > atLeast)
    for (node in texts) {
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()
        val text = layout.layoutInput.text.text
        // hasVisualOverflow also flags text narrower than its paragraph, so check what would really be hidden.
        // A line's own width, not its right edge: end-aligned text is laid out in the full width, then drawn in a narrower box.
        val cut = layout.didOverflowHeight || layout.multiParagraph.didExceedMaxLines ||
            (0 until layout.lineCount).any { layout.getLineRight(it) - layout.getLineLeft(it) > layout.size.width + 1f }
        assertFalse("\"$text\" is cut off", cut)
        val b = node.boundsInRoot
        assertTrue("\"$text\" at $b runs past the screen $screen", b.left >= screen.left - 1f && b.right <= screen.right + 1f)
        for (line in 0 until layout.lineCount - 1) {
            val end = layout.getLineEnd(line)
            if (end in 1 until text.length) {
                assertFalse("\"$text\" breaks inside a word", text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit())
            }
        }
    }
}
