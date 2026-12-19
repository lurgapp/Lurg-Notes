package pro.lurg.notes.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import java.util.Locale

data class SyntaxToken(val start: Int, val end: Int, val kind: String)

/** Lightweight, zero-dependency syntax highlighter for common fenced code languages. */
object CodeSyntaxHighlighter {
  private val cStyleLanguages = setOf(
    "kotlin", "kt", "java", "js", "javascript", "ts", "typescript", "jsx", "tsx",
    "go", "golang", "rust", "rs", "c", "cpp", "cc", "cxx", "h", "hpp", "cs", "csharp",
    "swift", "dart", "php", "scala", "groovy", "gradle", "json", "css", "scss",
  )
  private val hashCommentLanguages = setOf(
    "python", "py", "bash", "sh", "zsh", "shell", "yaml", "yml", "toml", "ini", "ruby", "rb", "r", "perl", "makefile", "dockerfile",
  )
  private val sqlLanguages = setOf("sql", "postgres", "postgresql", "mysql", "sqlite")

  private val keywords = setOf(
    "abstract", "as", "async", "await", "break", "case", "catch", "class", "const", "continue",
    "data", "def", "default", "do", "elif", "else", "enum", "except", "export", "extends",
    "false", "final", "finally", "fn", "for", "from", "fun", "func", "function", "if", "impl",
    "import", "in", "interface", "internal", "is", "lambda", "let", "loop", "match", "mut",
    "new", "nil", "none", "null", "object", "override", "package", "private", "protected",
    "pub", "public", "return", "sealed", "self", "static", "struct", "super", "switch", "this",
    "throw", "throws", "trait", "true", "try", "type", "typeof", "use", "val", "var", "void",
    "when", "where", "while", "with", "yield", "echo", "export", "then", "fi", "done", "esac",
    "select", "insert", "update", "delete", "create", "drop", "alter", "table", "into", "values",
    "join", "left", "right", "inner", "order", "group", "by", "limit", "and", "or", "not", "as",
  )

  private val numberRegex = Regex("""\b(?:0x[0-9a-fA-F]+|\d+(?:\.\d+)?)\b""")
  private val identRegex = Regex("""\b[A-Za-z_][A-Za-z0-9_]*\b""")
  private val annotationRegex = Regex("""@[A-Za-z_][A-Za-z0-9_]*""")

  fun tokenize(code: String, language: String?): List<SyntaxToken> {
    if (code.isEmpty() || code.length > 25_000) return emptyList()
    val lang = language?.trim()?.lowercase(Locale.ROOT).orEmpty()
    val useCComments = lang.isEmpty() || lang in cStyleLanguages
    val useHashComments = lang in hashCommentLanguages
    val useSqlComments = lang in sqlLanguages

    val tokens = mutableListOf<SyntaxToken>()
    var i = 0
    val n = code.length
    while (i < n) {
      val ch = code[i]
      when {
        useCComments && ch == '/' && i + 1 < n && code[i + 1] == '/' -> {
          val end = code.indexOf('\n', i).let { if (it < 0) n else it }
          tokens += SyntaxToken(i, end, "comment")
          i = end
        }
        useCComments && ch == '/' && i + 1 < n && code[i + 1] == '*' -> {
          val end = code.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
          tokens += SyntaxToken(i, end, "comment")
          i = end
        }
        useHashComments && ch == '#' -> {
          val end = code.indexOf('\n', i).let { if (it < 0) n else it }
          tokens += SyntaxToken(i, end, "comment")
          i = end
        }
        useSqlComments && ch == '-' && i + 1 < n && code[i + 1] == '-' -> {
          val end = code.indexOf('\n', i).let { if (it < 0) n else it }
          tokens += SyntaxToken(i, end, "comment")
          i = end
        }
        ch == '"' || ch == '\'' || ch == '`' -> {
          val start = i
          val quote = ch
          i++
          while (i < n) {
            if (code[i] == '\\' && i + 1 < n) { i += 2; continue }
            if (code[i] == quote) { i++; break }
            if (code[i] == '\n' && quote != '`') break
            i++
          }
          tokens += SyntaxToken(start, i, "string")
        }
        ch == '@' -> {
          val match = annotationRegex.matchAt(code, i)
          if (match != null) {
            tokens += SyntaxToken(match.range.first, match.range.last + 1, "annotation")
            i = match.range.last + 1
          } else i++
        }
        ch.isDigit() && (i == 0 || !code[i - 1].isLetterOrDigit() && code[i - 1] != '_') -> {
          val match = numberRegex.matchAt(code, i)
          if (match != null) {
            tokens += SyntaxToken(match.range.first, match.range.last + 1, "number")
            i = match.range.last + 1
          } else i++
        }
        ch.isLetter() || ch == '_' -> {
          val match = identRegex.matchAt(code, i)
          if (match != null) {
            val word = match.value
            val kind = when {
              word.lowercase(Locale.ROOT) in keywords && (word == word.lowercase(Locale.ROOT) || useSqlComments) -> "keyword"
              word.length > 1 && word[0].isUpperCase() && word.any { it.isLowerCase() } -> "type"
              else -> null
            }
            if (kind != null) tokens += SyntaxToken(match.range.first, match.range.last + 1, kind)
            i = match.range.last + 1
          } else i++
        }
        else -> i++
      }
    }
    return tokens
  }

  fun highlight(code: String, language: String?, baseColor: Color = Color(0xFFE6EDF3)): AnnotatedString {
    val tokens = tokenize(code, language)
    if (tokens.isEmpty()) return AnnotatedString(code, spanStyle = SpanStyle(color = baseColor))
    return buildAnnotatedString {
      append(code)
      addStyle(SpanStyle(color = baseColor), 0, code.length)
      tokens.forEach { token ->
        val style = when (token.kind) {
          "keyword" -> SpanStyle(color = Color(0xFFFF7B72), fontWeight = FontWeight.SemiBold)
          "string" -> SpanStyle(color = Color(0xFFA5D6FF))
          "comment" -> SpanStyle(color = Color(0xFF8B949E), fontStyle = FontStyle.Italic)
          "number" -> SpanStyle(color = Color(0xFF79C0FF))
          "type" -> SpanStyle(color = Color(0xFFFFA657))
          "annotation" -> SpanStyle(color = Color(0xFFD2A8FF))
          else -> null
        }
        if (style != null) addStyle(style, token.start, token.end)
      }
    }
  }
}
