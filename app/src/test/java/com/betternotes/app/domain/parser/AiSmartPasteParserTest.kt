package com.betternotes.app.domain.parser

import com.betternotes.app.domain.model.AnnotationKind
import com.betternotes.app.domain.model.NoteBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiSmartPasteParserTest {

    @Test
    fun parsesComplexChatGptMarkdownWithTablesMathCodeAndCallouts() {
        val chatGptOutput = """
            # Weekly Fitness & Nutrition Plan

            Here is your simple breakdown for the week.

            > [!IMPORTANT]
            > Stay hydrated and drink at least 2.5L of water daily.

            | Day | Focus | Duration |
            | --- | --- | --- |
            | Monday | Strength | 45 min |
            | Wednesday | Cardio | 30 min |

            The kinetic energy formula is:
            $$
            E = \frac{1}{2}mv^2
            $$

            ```python
            def calories_burned(minutes, rate=7.5):
                return minutes * rate
            ```

            - [ ] Buy groceries
            - [x] Pack gym bag
            1. Warm up for 5 minutes
            2. Stretch after cooling down
        """.trimIndent()

        val result = AiSmartPasteParser.parseMarkdown(chatGptOutput)
        assertTrue(result.isRichFormatted)
        assertEquals("Weekly Fitness & Nutrition Plan", result.suggestedTitle)

        val blocks = result.blocks
        assertTrue(blocks.any { it is NoteBlock.Heading && it.text == "Weekly Fitness & Nutrition Plan" })
        assertTrue(blocks.any { it is NoteBlock.Annotation && it.kind == AnnotationKind.IMPORTANT })
        val table = blocks.filterIsInstance<NoteBlock.Table>().first()
        assertEquals(listOf("Day", "Focus", "Duration"), table.headers)
        assertEquals(2, table.rows.size)
        assertEquals("Strength", table.rows[0][1])

        val math = blocks.filterIsInstance<NoteBlock.MathFormula>().first()
        assertTrue(math.latex.contains("\\frac{1}{2}"))

        val code = blocks.filterIsInstance<NoteBlock.Code>().first()
        assertEquals("python", code.language)
        assertTrue(code.code.contains("calories_burned"))

        val checklists = blocks.filterIsInstance<NoteBlock.ChecklistItem>()
        assertEquals(2, checklists.size)
        assertEquals(false, checklists[0].checked)
        assertEquals(true, checklists[1].checked)
    }

    @Test
    fun parsesHtmlClipboardFromMobileBrowser() {
        val html = """
            <h2>Claude Summary</h2>
            <p>This is <strong>very important</strong> for your meeting.</p>
            <table>
              <tr><th>Topic</th><th>Owner</th></tr>
              <tr><td>Design</td><td>Alex</td></tr>
            </table>
        """.trimIndent()

        val result = AiSmartPasteParser.parseClipboard(
            plainText = "Claude Summary\nThis is very important for your meeting.\nTopic Owner\nDesign Alex",
            htmlText = html
        )
        assertTrue(result.isRichFormatted)
        assertEquals("Claude Summary", result.suggestedTitle)
        assertTrue(result.blocks.any { it is NoteBlock.Table && it.headers == listOf("Topic", "Owner") })
    }

    @Test
    fun keyboardCuesConvertEffortlessly() {
        val noteBlock = KeyboardCueDetector.convertParagraphIfTriggered("b1", "Note: Remember passport")
        assertTrue(noteBlock is NoteBlock.Annotation && noteBlock.kind == AnnotationKind.NOTE && noteBlock.text == "Remember passport")

        val impBlock = KeyboardCueDetector.convertParagraphIfTriggered("b2", "! Call doctor at 3pm")
        assertTrue(impBlock is NoteBlock.Annotation && impBlock.kind == AnnotationKind.IMPORTANT && impBlock.text == "Call doctor at 3pm")

        val qBlock = KeyboardCueDetector.convertParagraphIfTriggered("b3", "? Is tax included")
        assertTrue(qBlock is NoteBlock.Annotation && qBlock.kind == AnnotationKind.QUESTION)

        val todoBlock = KeyboardCueDetector.convertParagraphIfTriggered("b4", "Todo: Pick up milk")
        assertTrue(todoBlock is NoteBlock.ChecklistItem && todoBlock.text == "Pick up milk" && !todoBlock.checked)

        val (pdfKind, pdfText) = KeyboardCueDetector.parsePdfAnnotationInput("! Check paragraph 4 before signing")
        assertEquals(AnnotationKind.IMPORTANT, pdfKind)
        assertEquals("Check paragraph 4 before signing", pdfText)
    }

    @Test
    fun parsesGeminiAndroidHtmlWithSpanFontWeightBoldHeadingsAndParagraphs() {
        val geminiPlain = """
            Short answer: 165Hz and 180Hz came from factory overclocking and cable limits. 240Hz brought the clean math back.
            By 2015, variable refresh rate (G-Sync and FreeSync) changed the rules.
            165Hz: Pushing 144Hz to the DisplayPort 1.2 limit
            165Hz did not start as a native panel speed. It started as a factory overclock.
            In October 2015, Asus launched the ROG Swift PG279Q.
            ◦ DisplayPort 1.2 carries 17.28 Gbps of usable video data.
            ◦ At 1440p with 8-bit color, 165Hz needs about 16.3 Gbps.
        """.trimIndent()

        val geminiHtml = """
            <div><p>Short answer: <span style="font-weight:700">165Hz</span> and <span style="font-weight: bold">180Hz</span> came from factory overclocking and cable limits. <b>240Hz</b> brought the clean math back.</p>
            <p>By 2015, variable refresh rate (G-Sync and FreeSync) changed the rules.</p>
            <p><b>165Hz: Pushing 144Hz to the DisplayPort 1.2 limit</b></p>
            <p>165Hz did not start as a native panel speed. It started as a factory overclock.</p>
            <p>In October 2015, Asus launched the <strong>ROG Swift PG279Q</strong>.</p>
            <ul><li>DisplayPort 1.2 carries 17.28 Gbps of usable video data.</li><li>At 1440p with 8-bit color, 165Hz needs about 16.3 Gbps.</li></ul></div>
        """.trimIndent()

        val result = AiSmartPasteParser.parseClipboard(geminiPlain, geminiHtml)
        assertTrue(result.isRichFormatted)

        // Paragraphs must NOT be merged together!
        val paragraphs = result.blocks.filterIsInstance<NoteBlock.Paragraph>()
        assertEquals(4, paragraphs.size)
        assertTrue(paragraphs[0].text.contains("**165Hz**"))
        assertTrue(paragraphs[0].text.contains("**180Hz**"))
        assertTrue(paragraphs[0].text.contains("**240Hz**"))
        assertTrue(paragraphs[3].text.contains("**ROG Swift PG279Q**"))

        // Standalone bold line must become a Heading block!
        val headings = result.blocks.filterIsInstance<NoteBlock.Heading>()
        assertEquals(1, headings.size)
        assertEquals("165Hz: Pushing 144Hz to the DisplayPort 1.2 limit", headings[0].text)

        // Bullet items preserved cleanly
        val bullets = result.blocks.filterIsInstance<NoteBlock.BulletItem>()
        assertEquals(2, bullets.size)

        // Mid-document subheading must NOT duplicate as top title!
        assertTrue(result.suggestedTitle != "165Hz: Pushing 144Hz to the DisplayPort 1.2 limit")
    }

    @Test
    fun decodesNumericHtmlEntitiesStrikethroughAndCombinedBoldItalicSpans() {
        val html = """
            <div>
              <p>It&#8217;s a <span style="font-weight:700;font-style:italic">crucial</span> change &#8212; <del>old pricing</del> is gone.</p>
              <p>Costs $100 for standard and $250 for pro, or 2 * 3 * 4 units.</p>
            </div>
        """.trimIndent()
        val result = AiSmartPasteParser.parseClipboard("It's a crucial change — old pricing is gone.", html)
        val paras = result.blocks.filterIsInstance<NoteBlock.Paragraph>()
        assertEquals(2, paras.size)
        assertTrue(paras[0].text.contains("It’s"))
        assertTrue(paras[0].text.contains("***crucial***"))
        assertTrue(paras[0].text.contains("—"))
        assertTrue(paras[0].text.contains("~~old pricing~~"))
    }

    @Test
    fun richInlineFormatterDoesNotMangleCurrencyOrSpacedAsterisks() {
        val palette = com.betternotes.app.ui.theme.LightEditorialPalette
        val currency = com.betternotes.app.ui.components.RichInlineTextFormatter.format(
            "Costs $100 for base and $250 for pro, total 2 * 3 * 4 units.",
            palette
        )
        assertEquals("Costs $100 for base and $250 for pro, total 2 * 3 * 4 units.", currency.text)
        assertTrue(currency.spanStyles.isEmpty())

        val realMath = com.betternotes.app.ui.components.RichInlineTextFormatter.format(
            "Energy is \$E = mc^2\$ and ~~wrong~~ **right**.",
            palette
        )
        assertTrue(realMath.text.contains("mc²"))
        assertTrue(realMath.text.contains("wrong"))
        assertTrue(realMath.text.contains("right"))
        assertTrue(!realMath.text.contains("**"))
        assertTrue(!realMath.text.contains("~~"))
    }

    @Test
    fun preservesSingleNewlineParagraphsAndHollowCircleBulletsInPlainText() {
        val plain = """
            First paragraph ends here.
            Second paragraph starts cleanly on a new line.
            Third paragraph is also distinct.
            ◦ Hollow bullet one
            ◦ Hollow bullet two
        """.trimIndent()

        val result = AiSmartPasteParser.parseMarkdown(plain)
        val paragraphs = result.blocks.filterIsInstance<NoteBlock.Paragraph>()
        val bullets = result.blocks.filterIsInstance<NoteBlock.BulletItem>()
        assertEquals(3, paragraphs.size)
        assertEquals(2, bullets.size)
        assertEquals("Hollow bullet one", bullets[0].text)
    }

    @Test
    fun suggestedTitleTrimsCleanlyAtWordBoundaryWithoutDuplicatingMidDocHeading() {
        val sample = """
            Short answer: **165Hz** and **180Hz** came from factory overclocking, costing ~$100 for base and $250 for pro.

            ### 165Hz: Pushing 144Hz to DisplayPort 1.2
            DisplayPort 1.2 carries **17.28 Gbps** of usable video data.
        """.trimIndent()

        val result = AiSmartPasteParser.parseMarkdown(sample)
        assertEquals("Short answer: 165Hz and 180Hz came from factory overclocking", result.suggestedTitle)
        assertTrue(result.blocks.any { it is NoteBlock.Heading && it.text.contains("DisplayPort 1.2") })
    }

    @Test
    fun latexFormatterProducesCleanReadableInlineMath() {
        val readable = LatexMathFormatter.toReadableInline("""\frac{a^2 + b^2}{2} + \alpha \leq \pi""")
        assertTrue(readable.contains("α"))
        assertTrue(readable.contains("≤"))
        assertTrue(readable.contains("π"))
        assertTrue(readable.contains("²"))
        assertTrue(!readable.contains("\\"))
    }

    @Test
    fun parsesChatGptOpenAiWebImagesAndUnescapesNumberedBackslashes() {
        val sample = """
            ### SOW-222: Social Policy and Planning

            ### 4\. Scope or Areas of Social Policy

            Scope means the different areas covered by Social Policy.

            ![Paying Forward and Investing in Children Now | UNICEF Bangladesh](https://images.openai.com/static-rsc-4/example1?purpose=fullsize)

            1\. Education Policy

            Ensuring educational opportunities for everyone.

            ![আরও ৪ লাখ প্রবীণ বয়স্ক ভাতা পাবেন](https://images.openai.com/static-rsc-4/example2?purpose=fullsize)

            2\. Health Policy

            Note: Your uploaded slide shows the heading of the formulation process.
        """.trimIndent()

        val result = AiSmartPasteParser.parseMarkdown(sample)
        assertTrue(result.isRichFormatted)
        assertTrue(result.hasWebImages)
        assertEquals(2, result.webImageCount)
        assertEquals("SOW-222: Social Policy and Planning", result.suggestedTitle)

        val headings = result.blocks.filterIsInstance<NoteBlock.Heading>()
        assertTrue(headings.any { it.text == "4. Scope or Areas of Social Policy" })
        assertTrue(headings.none { it.text.contains("\\.") })

        val images = result.blocks.filterIsInstance<NoteBlock.Image>()
        assertEquals(2, images.size)
        assertEquals("Paying Forward and Investing in Children Now | UNICEF Bangladesh", images[0].caption)
        assertEquals("https://images.openai.com/static-rsc-4/example1?purpose=fullsize", images[0].remoteUrl)
        assertEquals("", images[0].localPath)
        assertEquals("আরও ৪ লাখ প্রবীণ বয়স্ক ভাতা পাবেন", images[1].caption)

        val numbered = result.blocks.filterIsInstance<NoteBlock.NumberedItem>()
        assertEquals(2, numbered.size)
        assertEquals(1, numbered[0].number)
        assertEquals("Education Policy", numbered[0].text)
        assertEquals(2, numbered[1].number)
        assertEquals("Health Policy", numbered[1].text)

        assertTrue(result.blocks.any { it is NoteBlock.Annotation && it.kind == AnnotationKind.NOTE })
    }

    @Test
    fun parsesHtmlImagesAndBlocksUnsafeNonHttpImageSchemes() {
        val html = """
            <div>
              <p>Diagram below:</p>
              <img alt="Water Cycle" src="https://example.com/water.png?a=1&amp;b=2" />
              <img src="file:///etc/passwd" alt="Secret" />
            </div>
        """.trimIndent()

        val result = AiSmartPasteParser.parseClipboard("Diagram below:", html)
        val images = result.blocks.filterIsInstance<NoteBlock.Image>()
        assertEquals(1, images.size)
        assertEquals("Water Cycle", images[0].caption)
        assertEquals("https://example.com/water.png?a=1&b=2", images[0].remoteUrl)

        val unsafeMd = "![leak](file:///data/local/secret.png)\n![xss](javascript:alert(1))"
        val unsafeRes = AiSmartPasteParser.parseMarkdown(unsafeMd)
        assertEquals(0, unsafeRes.blocks.filterIsInstance<NoteBlock.Image>().size)
    }

    @Test
    fun upgradesLegacySavedBlocksWithRawWebImagesAndEscapedNumbers() {
        val legacyBlocks = listOf(
            NoteBlock.Heading(id = "h1", level = 3, text = "4\\. Scope or Areas"),
            NoteBlock.Paragraph(
                id = "p1",
                text = "![UNICEF Banner](https://images.openai.com/static-rsc-4/abc?purpose=fullsize)"
            ),
            NoteBlock.Paragraph(id = "p2", text = "1\\. Education Policy")
        )

        val upgraded = AiSmartPasteParser.upgradeLegacyBlocksIfNeeded(legacyBlocks)
        assertTrue(upgraded != null)
        assertEquals("4. Scope or Areas", (upgraded!![0] as NoteBlock.Heading).text)
        val img = upgraded[1] as NoteBlock.Image
        assertEquals("p1", img.id)
        assertEquals("UNICEF Banner", img.caption)
        assertEquals("https://images.openai.com/static-rsc-4/abc?purpose=fullsize", img.remoteUrl)
        val num = upgraded[2] as NoteBlock.NumberedItem
        assertEquals(1, num.number)
        assertEquals("Education Policy", num.text)
    }

    @Test
    fun unescapeMarkdownPreservesInlineCodeAndLatexMath() {
        val input = """1\. Use `foo\.bar` and formula $\frac{1}{2} + \alpha$ plus \(x + 1\) cleanly\."""
        val cleaned = AiSmartPasteParser.unescapeMarkdownText(input)
        assertEquals("""1. Use `foo\.bar` and formula $\frac{1}{2} + \alpha$ plus \(x + 1\) cleanly.""", cleaned)
    }
}
