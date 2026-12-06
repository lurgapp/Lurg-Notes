package pro.lurg.notes.data

import pro.lurg.notes.editor.MarkdownTables
import java.util.UUID

/**
 * Converts Markdown into durable [DocumentBlock] rows (used by sync and Wear OS)
 * and serializes blocks back to Markdown.
 */
object MarkdownBlockParser {
  private val headingRegex = Regex("""^(#{1,6})\s+(.*)$""")
  private val checklistRegex = Regex("""^[-*+]\s+\[([ xX]?)\]\s*(.*)$""")
  private val unicodeChecklistRegex = Regex("""^([☐☑])\s*(.*)$""")
  private val bulletRegex = Regex("""^[-*+•]\s+(.*)$""")
  private val numberedRegex = Regex("""^\d+[.)]\s+(.*)$""")
  private val dividerRegex = Regex("""^([-*_])(?:\s*\1){2,}\s*$""")
  private val imageRegex = Regex("""^!\[[^\]]*\]\(([^)]+)\)\s*$""")
  private val tableSeparatorCellRegex = Regex("""^:?-{2,}:?$""")

  fun markdownToBlocks(markdown: String): List<DocumentBlock> {
    val lines = normalizeMathDelimiters(markdown).replace("\r\n", "\n").replace('\r', '\n').lines()
    val result = mutableListOf<DocumentBlock>()
    var index = 0

    fun add(type: String, text: String = "", checked: Boolean = false, uri: String? = null) {
      result += DocumentBlock(
        id = UUID.randomUUID().toString(),
        position = "${(result.size + 1) * 1000}.0000000000",
        type = type,
        text = text,
        checked = checked,
        uri = uri
      )
    }

    while (index < lines.size) {
      val line = lines[index]
      val trimmed = line.trim()
      when {
        trimmed.startsWith("```") || trimmed.startsWith("~~~") -> {
          val fenceChar = trimmed.first()
          val fenceLen = trimmed.takeWhile { it == fenceChar }.length
          val closing = fenceChar.toString().repeat(fenceLen)
          val code = mutableListOf<String>()
          index += 1
          while (index < lines.size && !lines[index].trim().startsWith(closing)) {
            code += lines[index++]
          }
          add("code", code.joinToString("\n"))
        }

        isTableStart(lines, index) -> {
          val table = mutableListOf<String>()
          while (index < lines.size && lines[index].trim().isNotBlank() && '|' in lines[index]) {
            table += lines[index++].trim()
          }
          val normalizedTable = if (table.first().startsWith("|")) {
            table.joinToString("\n")
          } else {
            MarkdownTables.serialize(MarkdownTables.rows(table.joinToString("\n")))
          }
          add("table", normalizedTable)
          index -= 1
        }

        trimmed.startsWith("$$") -> {
          index = consumeDisplayMath(lines, index, ::add)
        }

        hasStandaloneDisplayMath(trimmed) -> {
          splitInlineDisplayMath(trimmed, ::add)
        }

        dividerRegex.matches(trimmed) -> add("divider")

        imageRegex.matchEntire(trimmed) != null -> {
          add("image", uri = imageRegex.matchEntire(trimmed)!!.groupValues[1].trim())
        }

        trimmed.startsWith("[PDF](") && trimmed.endsWith(")") -> {
          add("file", uri = trimmed.substringAfter("](").substringBeforeLast(")"))
        }

        headingRegex.matchEntire(trimmed) != null -> {
          val match = headingRegex.matchEntire(trimmed)!!
          val level = match.groupValues[1].length.coerceIn(1, 3)
          add("heading$level", match.groupValues[2].trim().replace(Regex("""\s+#+\s*$"""), ""))
        }

        isQuoteLine(trimmed) -> {
          val quoteLines = mutableListOf<String>()
          while (index < lines.size && isQuoteLine(lines[index].trim())) {
            val q = lines[index].trim()
            quoteLines += if (q.startsWith("> ")) q.drop(2) else q.drop(1)
            index += 1
          }
          add("quote", quoteLines.joinToString("\n"))
          index -= 1
        }

        checklistRegex.matchEntire(trimmed) != null -> {
          val match = checklistRegex.matchEntire(trimmed)!!
          add("checklist", match.groupValues[2], checked = match.groupValues[1].equals("x", ignoreCase = true))
        }

        unicodeChecklistRegex.matchEntire(trimmed) != null -> {
          val match = unicodeChecklistRegex.matchEntire(trimmed)!!
          add("checklist", match.groupValues[2], checked = match.groupValues[1] == "☑")
        }

        bulletRegex.matchEntire(trimmed) != null -> {
          add("bullet", bulletRegex.matchEntire(trimmed)!!.groupValues[1])
        }

        numberedRegex.matchEntire(trimmed) != null -> {
          add("numbered", numberedRegex.matchEntire(trimmed)!!.groupValues[1])
        }

        trimmed.isNotBlank() -> add("paragraph", line.trimStart())
      }
      index += 1
    }

    return result.ifEmpty { listOf(DocumentBlock(UUID.randomUUID().toString(), "1000.0000000000", "paragraph")) }
  }

  fun blocksToMarkdown(blocks: List<DocumentBlock>, separator: String = "\n"): String {
    var number = 0
    return blocks.joinToString(separator) { block ->
      if (block.type == "numbered") number++ else number = 0
      when (block.type) {
        "heading1" -> "# ${block.text}"
        "heading2" -> "## ${block.text}"
        "heading3" -> "### ${block.text}"
        "bullet" -> "- ${block.text}"
        "numbered" -> "$number. ${block.text}"
        "checklist" -> "- [${if (block.checked) "x" else " "}] ${block.text}"
        "quote" -> block.text.lineSequence().joinToString("\n") { "> $it" }
        "code" -> "```\n${block.text}\n```"
        "divider" -> "---"
        "math" -> "$$${block.text}$$"
        "image" -> "![Изображение](${block.uri.orEmpty()})"
        "file" -> "[PDF](${block.uri.orEmpty()})"
        else -> block.text
      }
    }
  }

  fun isTableStart(lines: List<String>, index: Int): Boolean {
    if (index + 1 >= lines.size) return false
    return '|' in lines[index].trim() && isMarkdownTableSeparator(lines[index + 1])
  }

  fun isMarkdownTableSeparator(line: String): Boolean {
    val trimmed = line.trim()
    if ('|' !in trimmed || '-' !in trimmed) return false
    val cells = MarkdownTables.cells(trimmed)
    return cells.isNotEmpty() && cells.all { tableSeparatorCellRegex.matches(it) }
  }

  private fun isQuoteLine(trimmed: String): Boolean = trimmed == ">" || trimmed.startsWith("> ")

  private fun consumeDisplayMath(
    lines: List<String>,
    startIndex: Int,
    add: (String, String, Boolean, String?) -> Unit
  ): Int {
    val trimmed = lines[startIndex].trim()
    val afterOpen = trimmed.removePrefix("$$")
    val closeOnSameLine = afterOpen.indexOf("$$")
    if (closeOnSameLine >= 0) {
      val formula = afterOpen.substring(0, closeOnSameLine).trim()
      val trailing = afterOpen.substring(closeOnSameLine + 2).trim()
      if (formula.isNotEmpty()) add("math", formula, false, null)
      if (trailing.isNotEmpty()) splitInlineDisplayMath(trailing, add)
      return startIndex
    }
    val math = StringBuilder(afterOpen)
    var index = startIndex + 1
    while (index < lines.size && !lines[index].contains("$$")) {
      math.append('\n').append(lines[index])
      index++
    }
    if (index < lines.size) math.append('\n').append(lines[index].substringBefore("$$"))
    val formula = math.toString().trim()
    if (formula.isNotEmpty()) add("math", formula, false, null)
    return index
  }

  private fun hasStandaloneDisplayMath(trimmed: String): Boolean {
    if (!trimmed.contains("$$")) return false
    var index = 0
    while (index < trimmed.length) {
      when {
        trimmed[index] == '\\' -> index += 2
        trimmed[index] == '`' -> {
          var run = 1
          while (index + run < trimmed.length && trimmed[index + run] == '`') run++
          val close = trimmed.indexOf("`".repeat(run), index + run)
          index = if (close >= 0) close + run else index + run
        }
        trimmed.startsWith("$$", index) -> {
          val close = trimmed.indexOf("$$", index + 2)
          if (close > index + 2) return true
          index += 2
        }
        else -> index++
      }
    }
    return false
  }

  private fun splitInlineDisplayMath(
    line: String,
    add: (String, String, Boolean, String?) -> Unit
  ) {
    val buffer = StringBuilder()
    var index = 0
    fun flushText() {
      val text = buffer.toString().trim()
      if (text.isNotEmpty()) add("paragraph", text, false, null)
      buffer.setLength(0)
    }
    while (index < line.length) {
      when {
        line[index] == '\\' && index + 1 < line.length -> {
          buffer.append(line[index]).append(line[index + 1])
          index += 2
        }
        line[index] == '`' -> {
          var run = 1
          while (index + run < line.length && line[index + run] == '`') run++
          val fence = "`".repeat(run)
          val close = line.indexOf(fence, index + run)
          if (close >= 0) {
            buffer.append(line, index, close + run)
            index = close + run
          } else {
            buffer.append(fence)
            index += run
          }
        }
        line.startsWith("$$", index) -> {
          val close = line.indexOf("$$", index + 2)
          if (close > index + 2) {
            flushText()
            val formula = line.substring(index + 2, close).trim()
            if (formula.isNotEmpty()) add("math", formula, false, null)
            index = close + 2
          } else {
            buffer.append("$$")
            index += 2
          }
        }
        else -> {
          buffer.append(line[index])
          index++
        }
      }
    }
    flushText()
  }
}
