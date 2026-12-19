package pro.lurg.notes.importing

import pro.lurg.notes.editor.InlineMarkdown
import java.util.Locale

object HtmlMarkdownConverter {
  fun htmlToMarkdown(source: String): String {
    var text = source.replace(Regex("(?is)<(script|style|head)[^>]*>.*?</\\1>"), "")
    val preBlocks = mutableListOf<String>()
    text = text.replace(Regex("(?is)<pre[^>]*>(.*?)</pre>")) { match ->
      val body = decodeEntities(
        match.groupValues[1]
          .replace(Regex("(?i)<br\\s*/?>"), "\n")
          .replace(Regex("<[^>]+>"), "")
      ).trim('\n', '\r')
      val token = "LURGPREBLOCK${preBlocks.size}TOKEN"
      preBlocks += "```\n$body\n```\n\n"
      "\n\n$token\n\n"
    }

    val tableTokens = mutableListOf<String>()
    text = text.replace(Regex("(?is)<table[^>]*>(.*?)</table>")) { match ->
      val converted = convertTable(match.groupValues[1])
      if (converted.isEmpty()) "" else {
        val token = "LURGTABLEBLOCK${tableTokens.size}TOKEN"
        tableTokens += converted
        "\n\n$token\n\n"
      }
    }

    text = text.replace(Regex("(?i)<br\\s*/?>"), "\n")
    text = text.replace(Regex("""(?is)<a\s+[^>]*href=["']([^"']+)["'][^>]*>(.*?)</a>""")) { match ->
      val url = decodeEntities(match.groupValues[1]).trim()
      val label = decodeEntities(match.groupValues[2].replace(Regex("<[^>]+>"), "")).trim()
      if (InlineMarkdown.safeLink(url) && label.isNotEmpty()) "[$label]($url)" else label.ifEmpty { url }
    }
    text = wrapInline(text, "strong|b", "**")
    text = wrapInline(text, "em|i", "*")
    text = wrapInline(text, "del|s|strike", "~~")
    text = text.replace(Regex("(?is)<code[^>]*>(.*?)</code>")) { match ->
      val inner = decodeEntities(match.groupValues[1].replace(Regex("<[^>]+>"), "")).trim()
      if (inner.isEmpty()) "" else "`$inner`"
    }
    text = text.replace(Regex("(?is)<h([1-6])[^>]*>(.*?)</h\\1>")) { match ->
      val level = match.groupValues[1].toIntOrNull()?.coerceIn(1, 6) ?: 1
      val heading = cleanBlockBody(match.groupValues[2])
      if (heading.isEmpty()) "" else "\n\n${"#".repeat(level)} $heading\n\n"
    }
    text = text.replace(Regex("(?is)<blockquote[^>]*>(.*?)</blockquote>")) { match ->
      val body = cleanBlockBody(match.groupValues[1])
      if (body.isEmpty()) "" else "\n\n" + body.lineSequence().joinToString("\n") { "> $it" } + "\n\n"
    }
    text = text.replace(Regex("(?i)<hr\\s*/?>"), "\n\n---\n\n")
    text = text.replace(Regex("(?is)<ol[^>]*>(.*?)</ol>")) { match ->
      var num = 0
      val items = Regex("(?is)<li[^>]*>(.*?)</li>").findAll(match.groupValues[1]).mapNotNull { item ->
        val body = cleanBlockBody(item.groupValues[1])
        if (body.isEmpty()) null else "${++num}. $body"
      }.toList()
      if (items.isEmpty()) "" else "\n\n" + items.joinToString("\n") + "\n\n"
    }
    text = text.replace(Regex("(?is)<li[^>]*>(.*?)</li>")) { match ->
      val body = cleanBlockBody(match.groupValues[1])
      if (body.isEmpty()) "" else "- $body\n"
    }
    text = text.replace(Regex("(?is)<p[^>]*>(.*?)</p>")) { match ->
      val body = cleanBlockBody(match.groupValues[1])
      if (body.isEmpty()) "" else "$body\n\n"
    }
    text = text.replace(Regex("(?i)</(?:div|section|article|tr|table|ul|ol)>"), "\n")
    text = text.replace(Regex("<[^>]+>"), "")
    text = decodeEntities(text)
    preBlocks.forEachIndexed { index, block ->
      text = text.replace("LURGPREBLOCK${index}TOKEN", block)
    }
    tableTokens.forEachIndexed { index, block ->
      text = text.replace("LURGTABLEBLOCK${index}TOKEN", block)
    }
    return text.replace(Regex("\n{3,}"), "\n\n").trim()
  }

  fun hasSemanticFormatting(html: String): Boolean {
    val lower = html.lowercase(Locale.ROOT)
    return Regex("""<(?:h[1-6]|strong|b|em|i|del|s|strike|code|pre|ul|ol|li|blockquote|table|hr)\b|<a\s+[^>]*href=""").containsMatchIn(lower)
  }

  fun decodeEntities(value: String): String {
    var text = value
      .replace("&nbsp;", " ")
      .replace("&amp;", "&")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&quot;", "\"")
      .replace("&apos;", "'")
      .replace("&#39;", "'")
    text = Regex("""&#x([0-9a-fA-F]+);""").replace(text) { match ->
      match.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: match.value
    }
    text = Regex("""&#(\d+);""").replace(text) { match ->
      match.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: match.value
    }
    return text
  }

  private fun wrapInline(source: String, tagPattern: String, marker: String): String =
    source.replace(Regex("(?is)<(?:$tagPattern)(?:\\s[^>]*)?>(.*?)</(?:$tagPattern)>")) { match ->
      val inner = cleanInlineBody(match.groupValues[1])
      if (inner.isEmpty()) "" else "$marker$inner$marker"
    }

  private fun cleanInlineBody(raw: String): String =
    decodeEntities(raw.replace(Regex("<[^>]+>"), "")).trim()

  private fun cleanBlockBody(raw: String): String =
    decodeEntities(raw.replace(Regex("<[^>]+>"), ""))
      .lines()
      .joinToString("\n") { it.trim() }
      .trim()

  private fun convertTable(tableHtml: String): String {
    val rows = Regex("(?is)<tr[^>]*>(.*?)</tr>").findAll(tableHtml).mapNotNull { rowMatch ->
      val cells = Regex("(?is)<(?:th|td)[^>]*>(.*?)</(?:th|td)>").findAll(rowMatch.groupValues[1]).map { cellMatch ->
        cleanTableCell(cellMatch.groupValues[1])
      }.toList()
      cells.takeIf { it.isNotEmpty() }
    }.toList()
    if (rows.isEmpty()) return ""
    val columns = rows.maxOf { it.size }.coerceAtLeast(1)
    val padded = rows.map { it + List(columns - it.size) { "" } }
    return buildString {
      append("| ").append(padded.first().joinToString(" | ")).append(" |\n")
      append("|").append(List(columns) { " --- |" }.joinToString("")).append("\n")
      padded.drop(1).forEach { row ->
        append("| ").append(row.joinToString(" | ")).append(" |\n")
      }
    }.trimEnd()
  }

  private fun cleanTableCell(raw: String): String {
    var cell = raw
      .replace(Regex("(?is)<a\\s+[^>]*href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>")) { match ->
        val url = decodeEntities(match.groupValues[1]).trim()
        val label = decodeEntities(match.groupValues[2].replace(Regex("<[^>]+>"), "")).trim()
        if (InlineMarkdown.safeLink(url) && label.isNotEmpty()) "[$label]($url)" else label.ifEmpty { url }
      }
    cell = wrapInline(cell, "strong|b", "**")
    cell = wrapInline(cell, "em|i", "*")
    cell = wrapInline(cell, "del|s|strike", "~~")
    cell = cell.replace(Regex("(?is)<code[^>]*>(.*?)</code>")) { match ->
      val inner = decodeEntities(match.groupValues[1].replace(Regex("<[^>]+>"), "")).trim()
      if (inner.isEmpty()) "" else "`$inner`"
    }
    cell = cell.replace(Regex("(?i)<br\\s*/?>"), "LURGBRTOKEN")
    cell = decodeEntities(cell.replace(Regex("<[^>]+>"), ""))
      .replace("\r\n", " ")
      .replace('\r', ' ')
      .replace('\n', ' ')
      .replace(Regex("\\s{2,}"), " ")
      .trim()
    return cell.replace("|", "\\|").replace("LURGBRTOKEN", "<br>")
  }
}
