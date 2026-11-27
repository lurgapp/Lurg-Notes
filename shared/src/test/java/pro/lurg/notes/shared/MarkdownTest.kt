package pro.lurg.notes.shared

import org.junit.Assert.*
import org.junit.Test

class MarkdownTest {
    @Test fun checklistTracksOriginalOffsetsAndSkipsCode() {
        val source = "# План\r\n\r\n- [ ] **Молоко**\r\n  - [X] *Кофе*\r\n\r\n> - [ ] Книга\r\n\r\n```md\r\n- [ ] Код\r\n```\r\n"
        val rows = parseMarkdown(source)
        val tasks = rows.mapNotNull { it.task }
        assertEquals(3, tasks.size)
        assertEquals(listOf(false, true, false), tasks.map { it.checked })
        assertEquals(1, rows.first().heading)
        assertEquals(1, rows.first { it.task == tasks[1] }.depth)
        assertTrue(rows.first { it.task == tasks[2] }.quote)
        val checked = toggleTask(source, tasks.first())
        assertEquals(source.replace("[ ] **", "[x] **"), checked)
        assertEquals(checked, toggleTask(checked, tasks.first()))
        assertEquals(source.replace("[X]", "[ ]"), toggleTask(source, tasks[1]))
        assertTrue(rows.any { it.code && it.spans.single().text == "- [ ] Код" })
        assertTrue(rows.first { it.task == tasks.first() }.spans.single().bold)
    }

    @Test fun supportsInlineMarkdownTablesLinksAndNumberedLists() {
        val rows = parseMarkdown(
            "3. *Курсив* и `код`\n\n| Товар | Цена |\n|---|---|\n| ~~Старый~~ | 10 |\n\n[Сайт](https://lurg.pro) [Ловушка](javascript:alert(1))"
        )
        assertEquals("3.", rows.first().marker)
        assertTrue(rows.first().spans.first().italic)
        assertTrue(rows.first().spans.last().code)
        assertTrue(rows[1].tableHeader)
        assertTrue(rows[2].cells.first().single().strike)
        assertEquals("https://lurg.pro", rows.last().spans.first().link)
        assertNull(rows.last().spans.last().link)
    }
}
