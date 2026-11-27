package pro.lurg.notes.importing

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.extractor.WordExtractor
import pro.lurg.notes.data.normalizeMathDelimiters
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.zip.ZipInputStream

data class ImportedDocument(val title: String, val markdown: String)

class DocumentImportException(message: String) : Exception(message)

/**
 * Reads the document formats that people actually paste into notes. Word/ODT/HTML/RTF are
 * converted to plain Markdown first, then the normal Markdown/math importer turns headings,
 * lists and formulas into editor blocks.
 */
object DocumentImporter {
    private const val MAX_BYTES = 16 * 1024 * 1024
    private const val MAX_CHARS = 60_000

    fun read(context: Context, uri: Uri): ImportedDocument {
        runCatching { PDFBoxResourceLoader.init(context.applicationContext) }
        val resolver = context.contentResolver
        val name = displayName(context, uri)
        val mime = runCatching { resolver.getType(uri) }.getOrNull()
        val bytes = try {
            resolver.openInputStream(uri)?.use { input -> readLimited(input) }
                ?: throw DocumentImportException("Не удалось открыть файл")
        } catch (error: DocumentImportException) {
            throw error
        } catch (error: Exception) {
            throw DocumentImportException("Не удалось открыть файл: ${error.message ?: "ошибка доступа"}")
        }
        return decodeDocument(bytes, name, mime)
    }

    /** Pure byte-level entry point, also used by unit tests. */
    fun decodeDocument(bytes: ByteArray, fileName: String, mime: String? = null): ImportedDocument {
        if (bytes.isEmpty()) throw DocumentImportException("Файл пустой")
        val kind = detectKind(bytes, fileName, mime)
        val raw = when (kind) {
            Kind.DOCX -> docxToText(bytes)
            Kind.DOC -> docToText(bytes)
            Kind.ODT -> odtToText(bytes)
            Kind.RTF -> rtfToText(bytes)
            Kind.HTML -> htmlToMarkdown(decodeText(bytes))
            Kind.EPUB -> epubToText(bytes)
            Kind.CSV -> csvToMarkdown(decodeText(bytes), fileName)
            Kind.JSON -> fenced(decodeText(bytes), "json")
            Kind.XML -> fenced(decodeText(bytes), "xml")
            Kind.PDF -> pdfToText(bytes)
            else -> decodeText(bytes)
        }
        val markdown = toMarkdown(raw, kind).take(MAX_CHARS).trim()
        if (markdown.isBlank()) throw DocumentImportException("В файле не найден текст")
        val title = fileName.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "Импортированная заметка" }
        return ImportedDocument(title, markdown)
    }

    private enum class Kind { TEXT, DOCX, DOC, ODT, RTF, HTML, EPUB, CSV, JSON, XML, PDF }

    private fun detectKind(bytes: ByteArray, name: String, mime: String?): Kind {
        val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val lowerMime = mime.orEmpty().lowercase(Locale.ROOT)
        val zipEntries = if (bytes.size > 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) zipEntryNames(bytes) else emptySet()
        if ("word/document.xml" in zipEntries) return Kind.DOCX
        if ("content.xml" in zipEntries && "mimetype" in zipEntries) return Kind.ODT
        if ("META-INF/container.xml" in zipEntries) return Kind.EPUB
        if (bytes.size > 8 && bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte() && bytes[2] == 0x11.toByte() && bytes[3] == 0xE0.toByte()) return Kind.DOC
        if (bytes.size > 4 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "{\\rt") return Kind.RTF
        if (bytes.size > 4 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "%PDF") return Kind.PDF
        if (bytes.size > 4 && String(bytes, 0, 4, Charsets.ISO_8859_1).trimStart().startsWith("<")) {
            val head = String(bytes, 0, minOf(bytes.size, 512), Charsets.ISO_8859_1).lowercase(Locale.ROOT)
            if ("<html" in head || "<!doctype html" in head) return Kind.HTML
        }
        return when (extension) {
            "docx", "docm", "dotx", "dotm" -> Kind.DOCX
            "doc", "dot" -> Kind.DOC
            "odt", "ott" -> Kind.ODT
            "rtf" -> Kind.RTF
            "html", "htm", "xhtml" -> Kind.HTML
            "epub" -> Kind.EPUB
            "csv", "tsv" -> Kind.CSV
            "json", "jsonl", "ndjson" -> Kind.JSON
            "xml", "svg" -> Kind.XML
            "pdf" -> Kind.PDF
            "md", "markdown", "mdown", "mkd", "txt", "text", "log", "tex", "org", "rst", "yaml", "yml", "ini", "conf", "properties" -> Kind.TEXT
            else -> when {
                lowerMime.contains("wordprocessingml") -> Kind.DOCX
                lowerMime == "application/msword" -> Kind.DOC
                lowerMime.contains("opendocument.text") -> Kind.ODT
                lowerMime.contains("rtf") -> Kind.RTF
                lowerMime.contains("html") -> Kind.HTML
                lowerMime.contains("epub") -> Kind.EPUB
                lowerMime.contains("csv") -> Kind.CSV
                lowerMime.contains("json") -> Kind.JSON
                lowerMime.contains("xml") -> Kind.XML
                lowerMime.contains("pdf") -> Kind.PDF
                else -> Kind.TEXT
            }
        }
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_BYTES) throw DocumentImportException("Файл больше 16 МБ")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun displayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index)?.takeIf { it.isNotBlank() }?.let { return it }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Импортированная заметка"
    }

    private fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8).replace("\u0000", "")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE).replace("\u0000", "")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE).replace("\u0000", "")
        }
        try {
            return Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString().replace("\u0000", "")
        } catch (_: CharacterCodingException) {
            // Russian documents from older editors are commonly Windows-1251.
        }
        val fallback = runCatching { Charset.forName("windows-1251") }.getOrNull() ?: Charsets.ISO_8859_1
        return String(bytes, fallback).replace("\u0000", "")
    }

    private fun zipEntryNames(bytes: ByteArray): Set<String> {
        val names = mutableSetOf<String>()
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    names += entry.name
                    entry = zip.nextEntry
                }
            }
        }
        return names
    }

    private fun zipEntry(bytes: ByteArray, name: String): ByteArray? {
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name == name) {
                        val out = ByteArrayOutputStream()
                        zip.copyTo(out)
                        return out.toByteArray()
                    }
                    entry = zip.nextEntry
                }
            }
        }
        return null
    }

    private fun docxToText(bytes: ByteArray): String {
        val xml = zipEntry(bytes, "word/document.xml")?.toString(Charsets.UTF_8)
            ?: throw DocumentImportException("В DOCX не найден документ")
        val paragraphs = Regex("""<w:p(?:\s[^>]*)?>.*?</w:p>""", RegexOption.DOT_MATCHES_ALL).findAll(xml)
        val out = StringBuilder()
        for (paragraph in paragraphs) {
            val content = paragraph.value
            val text = Regex("""<w:t(?:\s[^>]*)?>(.*?)</w:t>""", RegexOption.DOT_MATCHES_ALL)
                .findAll(content.replace(Regex("""<w:(?:br|cr)\s*/?>"""), "\n").replace(Regex("""<w:tab\s*/>"""), "\t"))
                .joinToString("") { decodeEntities(it.groupValues[1]) }
            val style = Regex("""<w:pStyle[^>]*w:val=["']([^"']+)["']""").find(content)?.groupValues?.get(1).orEmpty()
            val outline = Regex("""<w:outlineLvl[^>]*w:val=["'](\d+)["']""").find(content)?.groupValues?.get(1)?.toIntOrNull()
            val heading = headingLevel(style) ?: outline?.let { it + 1 }
            val bullet = content.contains("<w:numPr")
            if (text.isBlank() && heading == null && !bullet) continue
            val prefix = when {
                heading != null -> "#".repeat(heading.coerceIn(1, 6)) + " "
                bullet -> "- "
                else -> ""
            }
            out.append(prefix).append(text.trim()).append("\n\n")
        }
        return out.toString()
    }

    private fun headingLevel(style: String): Int? {
        if (style.isBlank()) return null
        val value = style.lowercase(Locale.ROOT)
        if (value == "title") return 1
        Regex("""(?:heading|заголовок)\s*([1-6])""").find(value)?.let { return it.groupValues[1].toInt() }
        if (value.matches(Regex("[1-6]"))) return value.toInt()
        return null
    }

    private fun pdfToText(bytes: ByteArray): String {
        try {
            PDDocument.load(ByteArrayInputStream(bytes)).use { document ->
                return PDFTextStripper().getText(document)
            }
        } catch (error: Throwable) {
            throw DocumentImportException("Не удалось прочитать PDF: ${error.message ?: "неизвестная ошибка"}")
        }
    }

    private fun docToText(bytes: ByteArray): String {
        try {
            val document = HWPFDocument(ByteArrayInputStream(bytes))
            return try {
                WordExtractor(document).paragraphText.joinToString("\n\n")
            } finally {
                document.close()
            }
        } catch (error: Throwable) {
            throw DocumentImportException("Не удалось прочитать DOC: ${error.message ?: "неизвестная ошибка"}")
        }
    }

    private fun odtToText(bytes: ByteArray): String {
        val xml = zipEntry(bytes, "content.xml")?.toString(Charsets.UTF_8)
            ?: throw DocumentImportException("В ODT не найден текст")
        val out = StringBuilder()
        val blocks = Regex("""<text:(p|h)(?:\s[^>]*)?>(.*?)</text:\1>""", RegexOption.DOT_MATCHES_ALL).findAll(xml)
        for (block in blocks) {
            val level = Regex("""text:outline-level=["'](\d+)["']""").find(block.value)?.groupValues?.get(1)?.toIntOrNull()
            var body = block.groupValues[2]
            body = Regex("""<text:s(?:\s+text:c=["'](\d+)["'])?\s*/>""").replace(body) { match ->
                " ".repeat(match.groupValues[1].toIntOrNull()?.coerceIn(1, 20) ?: 1)
            }
            body = body.replace(Regex("""<text:(?:line-break|tab)\s*/>"""), "\n")
            val text = decodeEntities(body.replace(Regex("<[^>]+>"), "")).trim()
            if (text.isBlank()) continue
            val prefix = if (block.groupValues[1] == "h") "#".repeat((level ?: 1).coerceIn(1, 6)) + " " else ""
            out.append(prefix).append(text).append("\n\n")
        }
        return out.toString()
    }

    private fun rtfToText(bytes: ByteArray): String {
        val source = String(bytes, Charsets.ISO_8859_1)
        val out = StringBuilder()
        var charset = Charset.forName("windows-1252")
        var index = 0
        var skip = 0
        var unicodeSkip = 0
        val skipDestinations = setOf(
            "fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "header", "footer",
            "footnote", "annotation", "field", "fldinst", "listtable", "listoverridetable",
            "rsidtbl", "generator", "xmlnstbl", "themedata", "colorschememapping", "datastore",
        )
        while (index < source.length) {
            val char = source[index]
            if (skip > 0) {
                when (char) {
                    '{' -> skip++
                    '}' -> skip--
                }
                index++
                continue
            }
            when {
                char == '{' -> {
                    val look = source.substring(index + 1, minOf(source.length, index + 64)).trimStart()
                    var cursor = 0
                    if (look.startsWith("\\")) cursor = 1
                    if (cursor < look.length && look[cursor] == '*') cursor++
                    if (cursor < look.length && look[cursor] == '\\') cursor++
                    val destination = look.substring(cursor).takeWhile { it.isLetter() }.lowercase(Locale.ROOT)
                    if (destination in skipDestinations) {
                        skip = 1
                    }
                    index++
                }
                char == '}' -> index++
                char == '\\' -> {
                    index++
                    if (index >= source.length) break
                    val next = source[index]
                    when {
                        next == '\'' -> {
                            if (index + 2 < source.length) {
                                val value = source.substring(index + 1, index + 3).toIntOrNull(16)
                                if (value != null) {
                                    index += 3
                                    if (unicodeSkip > 0) {
                                        unicodeSkip--
                                    } else {
                                        out.append(String(byteArrayOf(value.toByte()), charset))
                                    }
                                    continue
                                }
                            }
                            index++
                        }
                        next == '\\' || next == '{' || next == '}' -> {
                            out.append(next)
                            index++
                        }
                        next == '~' -> {
                            out.append('\u00A0')
                            index++
                        }
                        next == '-' || next == '_' -> index++
                        next == '*' -> index++
                        next.isLetter() -> {
                            val start = index
                            while (index < source.length && source[index].isLetter()) index++
                            val word = source.substring(start, index).lowercase(Locale.ROOT)
                            val numberStart = index
                            if (index < source.length && (source[index] == '-' || source[index].isDigit())) {
                                index++
                                while (index < source.length && source[index].isDigit()) index++
                            }
                            val parameter = source.substring(numberStart, index).toIntOrNull()
                            if (index < source.length && source[index] == ' ') index++
                            when (word) {
                                "ansicpg" -> if (parameter != null) {
                                    charset = runCatching { Charset.forName("windows-$parameter") }.getOrDefault(charset)
                                }
                                "uc" -> unicodeSkip = parameter ?: 1
                                "u" -> if (parameter != null) {
                                    out.append((if (parameter < 0) parameter + 65536 else parameter).toChar())
                                    unicodeSkip = 1
                                }
                                "par", "line", "sect", "page" -> {
                                    out.append('\n')
                                    unicodeSkip = 0
                                }
                                "tab" -> out.append('\t')
                                "emdash" -> out.append('—')
                                "endash" -> out.append('–')
                                "lquote" -> out.append('«')
                                "rquote" -> out.append('»')
                                "ldblquote" -> out.append('“')
                                "rdblquote" -> out.append('”')
                                "bullet" -> out.append('•')
                                "plain" -> Unit
                                else -> if (unicodeSkip > 0) unicodeSkip--
                            }
                        }
                        else -> index++
                    }
                }
                else -> {
                    if (unicodeSkip > 0) {
                        unicodeSkip--
                    } else if (char != '\r' && char != '\n' && char != '\u0000') {
                        out.append(char)
                    }
                    index++
                }
            }
        }
        return out.toString()
    }

    private fun htmlToMarkdown(source: String): String {
        var text = source.replace(Regex("(?is)<(script|style|head)[^>]*>.*?</\\1>"), "")
        text = text.replace(Regex("(?is)<pre[^>]*>(.*?)</pre>")) { match ->
            "```\n" + decodeEntities(match.groupValues[1].replace(Regex("<[^>]+>"), "")) + "\n```\n\n"
        }
        text = text.replace(Regex("(?is)<h([1-6])[^>]*>(.*?)</h\\1>")) { match ->
            val level = match.groupValues[1].toIntOrNull()?.coerceIn(1, 6) ?: 1
            "#".repeat(level) + " " + decodeEntities(match.groupValues[2].replace(Regex("<[^>]+>"), "")).trim() + "\n\n"
        }
        text = text.replace(Regex("(?is)<li[^>]*>(.*?)</li>")) { match ->
            "- " + decodeEntities(match.groupValues[1].replace(Regex("<[^>]+>"), "")).trim() + "\n"
        }
        text = text.replace(Regex("(?is)<p[^>]*>(.*?)</p>")) { match ->
            decodeEntities(match.groupValues[1].replace(Regex("<[^>]+>"), "")).trim() + "\n\n"
        }
        text = text.replace(Regex("(?i)<br\\s*/?>"), "\n")
        text = text.replace(Regex("(?is)<(strong|b)[^>]*>(.*?)</\\1>")) { match ->
            "**" + decodeEntities(match.groupValues[2].replace(Regex("<[^>]+>"), "")).trim() + "**"
        }
        text = text.replace(Regex("(?is)<(em|i)[^>]*>(.*?)</\\1>")) { match ->
            "*" + decodeEntities(match.groupValues[2].replace(Regex("<[^>]+>"), "")).trim() + "*"
        }
        text = text.replace(Regex("(?is)<code[^>]*>(.*?)</code>")) { match ->
            "`" + decodeEntities(match.groupValues[1].replace(Regex("<[^>]+>"), "")).trim() + "`"
        }
        text = text.replace(Regex("(?i)</(?:div|section|article|tr|table|ul|ol)>"), "\n")
        text = text.replace(Regex("<[^>]+>"), "")
        return decodeEntities(text)
    }

    private fun epubToText(bytes: ByteArray): String {
        val names = zipEntryNames(bytes)
        val htmlNames = names.filter { it.endsWith(".xhtml", true) || it.endsWith(".html", true) || it.endsWith(".htm", true) }
            .sorted()
        if (htmlNames.isEmpty()) throw DocumentImportException("В EPUB не найден текст")
        return htmlNames.mapNotNull { name -> zipEntry(bytes, name)?.let { htmlToMarkdown(decodeText(it)) } }
            .joinToString("\n\n---\n\n")
    }

    private fun csvToMarkdown(source: String, fileName: String): String {
        val delimiter = if (fileName.endsWith(".tsv", true)) '\t' else ','
        val rows = parseCsv(source, delimiter)
        if (rows.isEmpty()) return source
        if (rows.size > 400 || rows.maxOfOrNull { it.size } ?: 0 > 20) return source
        val columns = rows.maxOf { it.size }
        val normalized = rows.map { row -> row + List(columns - row.size) { "" } }
        fun cell(value: String): String = value.replace("|", "\\|").replace("\n", "<br>").trim()
        val header = normalized.first()
        return buildString {
            append("| ").append(header.joinToString(" | ") { cell(it) }).append(" |\n")
            append("|").append(List(columns) { " --- |" }.joinToString("")).append("\n")
            normalized.drop(1).forEach { row ->
                append("| ").append(row.joinToString(" | ") { cell(it) }).append(" |\n")
            }
        }.trim()
    }

    private fun parseCsv(source: String, delimiter: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var index = 0
        while (index < source.length) {
            val char = source[index]
            when {
                char == '"' && quoted && index + 1 < source.length && source[index + 1] == '"' -> {
                    cell.append('"')
                    index += 2
                    continue
                }
                char == '"' -> quoted = !quoted
                char == delimiter && !quoted -> {
                    row += cell.toString()
                    cell.setLength(0)
                }
                (char == '\n' || char == '\r') && !quoted -> {
                    if (char == '\r' && index + 1 < source.length && source[index + 1] == '\n') index++
                    row += cell.toString()
                    cell.setLength(0)
                    if (row.any { it.isNotBlank() }) rows += row.toList()
                    row.clear()
                }
                else -> cell.append(char)
            }
            index++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) {
            row += cell.toString()
            if (row.any { it.isNotBlank() }) rows += row.toList()
        }
        return rows
    }

    private fun fenced(source: String, language: String): String = "```$language\n${source.trim()}\n```"

    private fun toMarkdown(raw: String, kind: Kind): String {
        val normalized = normalizeMathDelimiters(raw.replace("\r\n", "\n").replace('\r', '\n').replace("\u0000", ""))
        return when (kind) {
            Kind.HTML, Kind.CSV, Kind.JSON, Kind.XML, Kind.EPUB -> normalized.trim()
            else -> plainTextToMarkdown(normalized)
        }
    }

    private fun plainTextToMarkdown(source: String): String {
        val lines = source.lines()
        val out = StringBuilder()
        val paragraph = StringBuilder()
        var fence: String? = null
        fun flush() {
            val value = paragraph.toString().trim()
            if (value.isNotEmpty()) {
                if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append("\n\n")
                out.append(value)
            }
            paragraph.setLength(0)
        }
        for (line in lines) {
            val trimmed = line.trim()
            if (fence != null) {
                out.append('\n').append(line)
                if (trimmed.startsWith(fence)) { fence = null; out.append('\n') }
                continue
            }
            when {
                trimmed.isBlank() -> {
                    flush()
                    if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append("\n")
                }
                trimmed.startsWith("```") || trimmed.startsWith("~~~") -> {
                    flush()
                    if (out.isNotEmpty() && !out.endsWith("\n")) out.append('\n')
                    fence = trimmed.take(3)
                    out.append(line).append('\n')
                }
                isMarkdownLine(trimmed) -> {
                    flush()
                    if (out.isNotEmpty() && !out.endsWith("\n")) out.append('\n')
                    out.append(line.trimEnd()).append('\n')
                }
                else -> {
                    if (paragraph.isNotEmpty()) paragraph.append(' ')
                    paragraph.append(trimmed)
                }
            }
        }
        flush()
        return out.toString().trim()
    }

    private fun isMarkdownLine(line: String): Boolean {
        if (Regex("""^#{1,6}\s""").containsMatchIn(line)) return true
        if (Regex("""^[-*+]\s""").containsMatchIn(line)) return true
        if (Regex("""^\d+[.)]\s""").containsMatchIn(line)) return true
        if (line.startsWith(">")) return true
        if (line.startsWith("|")) return true
        if (line.startsWith("$$") || line.startsWith("\\[") || line.startsWith("\\(")) return true
        if (line.startsWith("\\begin{")) return true
        if (line == "---" || line == "***" || line == "___") return true
        if (line.startsWith("    ")) return true
        return false
    }

    private fun decodeEntities(value: String): String {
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
}
