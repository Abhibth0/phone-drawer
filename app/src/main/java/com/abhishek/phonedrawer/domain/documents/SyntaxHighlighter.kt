package com.abhishek.phonedrawer.domain.documents

enum class TokenKind { KEYWORD, STRING, NUMBER, COMMENT, TAG, HEADING, PROPERTY }

data class Token(val start: Int, val end: Int, val kind: TokenKind)

/** Small regex tokenizer. It colours text only; nothing is parsed or executed. */
object SyntaxHighlighter {
    private class Grammar(val rules: List<Pair<TokenKind, Regex>>)

    private fun words(list: String, ignoreCase: Boolean = false) =
        TokenKind.KEYWORD to Regex("\\b(?:" + list.trim().replace(Regex("\\s+"), "|") + ")\\b", if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet())

    private val doubleQuoted = TokenKind.STRING to Regex("\"(?:\\\\.|[^\"\\\\\\n])*\"?")
    private val singleQuoted = TokenKind.STRING to Regex("'(?:\\\\.|[^'\\\\\\n])*'?")
    private val template = TokenKind.STRING to Regex("`(?:\\\\.|[^`\\\\])*`?")
    private val triple = TokenKind.STRING to Regex("\"\"\"[\\s\\S]*?(?:\"\"\"|$)|'''[\\s\\S]*?(?:'''|$)")
    private val slashComment = TokenKind.COMMENT to Regex("//[^\\n]*|/\\*[\\s\\S]*?(?:\\*/|$)")
    private val hashComment = TokenKind.COMMENT to Regex("(?m)(?<![\\w$&])#[^\\n]*")
    private val number = TokenKind.NUMBER to Regex("\\b(?:0[xX][0-9a-fA-F_]+|0[bB][01_]+|\\d[\\d_]*(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)[fFlLuU]*\\b")

    private fun c(keywords: String, vararg extra: Pair<TokenKind, Regex>) = Grammar(listOf(slashComment, *extra, doubleQuoted, singleQuoted, number, words(keywords)))

    private val kotlin = c("abstract actual annotation as break by catch class companion const constructor continue crossinline data do else enum expect external false final finally for fun get if import in infix init inline inner interface internal is it lateinit noinline null object open operator out override package private protected public reified return sealed set super suspend tailrec this throw true try typealias val value var vararg when where while", triple)
    private val java = c("abstract assert boolean break byte case catch char class const continue default do double else enum extends false final finally float for goto if implements import instanceof int interface long native new null package private protected public record return sealed short static strictfp super switch synchronized this throw throws transient true try var void volatile while yield")
    private val javascript = c("abstract any as async await boolean break case catch class const continue debugger declare default delete do else enum export extends false finally for from function get if implements import in instanceof interface keyof let namespace never new null number of private protected public readonly return set static string super switch this throw true try type typeof undefined unknown var void while with yield", template)
    private val cLike = c("alignas alignof auto bool break case catch char class const constexpr continue decltype default define delete do double else endif enum explicit extern false float for friend goto if ifdef ifndef include inline int long mutable namespace new noexcept nullptr operator override private protected public pragma register return short signed sizeof static struct switch template this throw true try typedef typename union unsigned using virtual void volatile while")
    private val go = c("break case chan const continue default defer else fallthrough false for func go goto if import interface let map match mod mut nil package pub range return select struct switch true type use var where while impl trait enum self", template)
    private val php = Grammar(listOf(slashComment, hashComment, doubleQuoted, singleQuoted, TokenKind.PROPERTY to Regex("\\$\\w+"), number, words("abstract and array as break callable case catch class clone const continue declare default do echo else elseif empty endfor endforeach endif endswitch endwhile enum extends false final finally fn for foreach function global if implements include include_once instanceof interface isset list match namespace new null or print private protected public readonly require require_once return static switch throw trait true try unset use var while yield")))
    private val python = Grammar(listOf(triple, hashComment, doubleQuoted, singleQuoted, number, words("and as assert async await break case class continue def del elif else except False finally for from global if import in is lambda match None nonlocal not or pass raise return self True try while with yield")))
    private val shell = Grammar(listOf(hashComment, doubleQuoted, singleQuoted, TokenKind.PROPERTY to Regex("\\$\\{?\\w+\\}?"), number, words("break case continue do done elif else esac exit export fi for function if in local read return set shift then unset until while")))
    private val sql = Grammar(listOf(TokenKind.COMMENT to Regex("--[^\\n]*|/\\*[\\s\\S]*?(?:\\*/|$)"), doubleQuoted, singleQuoted, number, words("add all alter and as asc begin between by case check column commit constraint create cross database default delete desc distinct drop else end exists foreign from full group having if in index inner insert into is join key left like limit not null offset on or order outer primary references replace right rollback select set table then transaction trigger union unique update values view when where with", ignoreCase = true)))
    private val json = Grammar(listOf(TokenKind.PROPERTY to Regex("\"(?:\\\\.|[^\"\\\\\\n])*\"(?=\\s*:)"), doubleQuoted, number, words("true false null")))
    private val markup = Grammar(listOf(TokenKind.COMMENT to Regex("<!--[\\s\\S]*?(?:-->|$)"), TokenKind.TAG to Regex("</?[A-Za-z][\\w:.-]*|/?>"), TokenKind.PROPERTY to Regex("\\b[\\w:-]+(?==[\"'])"), doubleQuoted, singleQuoted))
    private val css = Grammar(listOf(TokenKind.COMMENT to Regex("/\\*[\\s\\S]*?(?:\\*/|$)"), doubleQuoted, singleQuoted, TokenKind.KEYWORD to Regex("@[\\w-]+"), TokenKind.PROPERTY to Regex("[\\w-]+(?=\\s*:[^:\\{\\}]*[;\\}])"), TokenKind.TAG to Regex("[.#][A-Za-z_][\\w-]*"), TokenKind.NUMBER to Regex("#[0-9a-fA-F]{3,8}\\b|\\b\\d+(?:\\.\\d+)?(?:px|em|rem|%|vh|vw|s|ms|deg|fr)?")))
    private val markdown = Grammar(listOf(TokenKind.STRING to Regex("```[\\s\\S]*?(?:```|$)|`[^`\\n]+`"), TokenKind.HEADING to Regex("(?m)^#{1,6} [^\\n]*"), TokenKind.KEYWORD to Regex("\\*\\*[^*\\n]+\\*\\*|__[^_\\n]+__"), TokenKind.TAG to Regex("\\[[^\\]\\n]+\\]\\([^)\\n]+\\)"), TokenKind.PROPERTY to Regex("(?m)^\\s*(?:[-*+]|\\d+\\.) ")))
    private val config = Grammar(listOf(hashComment, TokenKind.COMMENT to Regex("(?m)^\\s*;[^\\n]*"), TokenKind.TAG to Regex("(?m)^\\s*\\[[^\\]\\n]*\\]"), TokenKind.PROPERTY to Regex("(?m)^\\s*[\\w.-]+(?=\\s*[:=])"), doubleQuoted, singleQuoted, number, words("true false null yes no on off")))
    private val log = Grammar(listOf(TokenKind.COMMENT to Regex("(?i)\\b(?:debug|trace|verbose)\\b"), TokenKind.KEYWORD to Regex("(?i)\\b(?:error|fatal|exception|severe)\\b"), TokenKind.HEADING to Regex("(?i)\\bwarn(?:ing)?\\b"), TokenKind.NUMBER to Regex("\\b\\d{2,4}[-/]\\d{2}[-/]\\d{2,4}\\b|\\b\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d+)?\\b"), doubleQuoted))

    private fun grammar(extension: String): Grammar? = when (extension) {
        "kt", "kts", "gradle", "swift", "dart" -> kotlin
        "java", "cs" -> java
        "js", "mjs", "jsx", "ts", "tsx" -> javascript
        "c", "h", "cpp", "cc", "hpp" -> cLike
        "go", "rs" -> go
        "php" -> php
        "py", "rb" -> python
        "sh", "bash" -> shell
        "sql" -> sql
        "json" -> json
        "html", "htm", "xml", "svg" -> markup
        "css", "scss" -> css
        "md", "markdown" -> markdown
        "yaml", "yml", "toml", "ini", "conf", "cfg", "properties" -> config
        "log" -> log
        else -> null
    }

    fun supports(extension: String) = grammar(extension) != null

    /** Tokens of [text] in order, never overlapping. Earlier rules win where two match. */
    fun tokens(text: CharSequence, extension: String): List<Token> {
        val rules = grammar(extension)?.rules ?: return emptyList()
        val next = Array(rules.size) { rules[it].second.find(text) }
        val tokens = ArrayList<Token>()
        var position = 0
        while (true) {
            var best = -1
            for (i in rules.indices) {
                var match = next[i]
                while (match != null && (match.range.first < position || match.range.isEmpty())) {
                    match = if (position >= text.length) null else rules[i].second.find(text, maxOf(position, match.range.first + 1))
                }
                next[i] = match
                if (match != null && (best < 0 || match.range.first < next[best]!!.range.first)) best = i
            }
            if (best < 0) return tokens
            val match = next[best]!!
            tokens += Token(match.range.first, match.range.last + 1, rules[best].first)
            position = match.range.last + 1
        }
    }
}
