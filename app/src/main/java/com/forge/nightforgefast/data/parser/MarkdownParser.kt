package com.forge.nightforgefast.data.parser

import java.io.File

/**
 * Markdown (.md / .markdown) -> plain text for the speech pipeline.
 *
 * Only the words are kept: heading markers, emphasis, links (labels stay,
 * URLs go), images, fenced code blocks, YAML front matter, blockquote/list
 * markers and inline HTML are stripped. ATX headings (`#`, `##`, ...) become
 * chapter breaks when at least two headings have body text; otherwise the
 * usual [TxtParser.detectChapters] heuristics (or ~4k-char parts) apply.
 */
object MarkdownParser {

    fun parse(file: File): EpubParser.ParsedBook {
        var raw = file.readText(Charsets.UTF_8)
        if (raw.startsWith("\uFEFF")) raw = raw.removePrefix("\uFEFF")
        val derivedTitle = sequenceOf(file.nameWithoutExtension, file.name)
            .firstOrNull { it.isNotBlank() && it != "source" && it != "download" && !it.startsWith("source.") }
        return parseText(raw, derivedTitle)
    }

    fun parseText(raw: String, title: String? = null): EpubParser.ParsedBook {
        val lines = stripFrontMatter(raw.replace("\r\n", "\n").replace('\r', '\n').split('\n'))
        val plain = StringBuilder()
        val sections = ArrayList<Pair<String, StringBuilder>>()
        val preamble = StringBuilder()
        var current: StringBuilder? = null
        var inFence = false

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (isFence(trimmed)) {
                inFence = !inFence
                continue
            }
            if (inFence) continue

            val heading = atxHeading(rawLine)
            if (heading != null) {
                val headingText = cleanInline(heading)
                if (headingText.isNotEmpty()) {
                    plain.append(headingText).append('\n')
                    val body = StringBuilder()
                    sections += headingText to body
                    current = body
                }
                continue
            }

            if (isRule(trimmed)) {
                plain.append('\n')
                current?.append('\n')
                continue
            }
            if (isLinkReference(trimmed)) continue

            val cleaned = cleanInline(stripBlockPrefix(rawLine))
            plain.append(cleaned).append('\n')
            if (current != null) current.append(cleaned).append('\n') else preamble.append(cleaned).append('\n')
        }

        val headingChapters = sections.mapNotNull { (t, b) ->
            val body = collapseBlank(b.toString()).trim()
            if (body.isNotEmpty()) t to body else null
        }.toMutableList()

        // Text before the first heading (e.g. a preface without its own heading)
        // belongs with the first chapter rather than being dropped.
        val lead = collapseBlank(preamble.toString()).trim()
        val chapters: List<EpubParser.ParsedChapter> = when {
            headingChapters.size >= 2 -> {
                if (lead.isNotEmpty()) {
                    val first = headingChapters[0]
                    headingChapters[0] = first.first to (lead + "\n\n" + first.second)
                }
                headingChapters.map { (t, b) -> EpubParser.ParsedChapter(t, b) }
            }
            else -> TxtParser.detectChapters(collapseBlank(plain.toString()))
        }
        require(chapters.isNotEmpty()) { "Markdown produced no readable content" }
        return EpubParser.ParsedBook(title, null, chapters)
    }

    // ------------------------------------------------------------------ blocks

    private fun stripFrontMatter(lines: List<String>): List<String> {
        if (lines.firstOrNull()?.trim() != "---") return lines
        val end = lines.drop(1).take(60).indexOfFirst {
            val t = it.trim()
            t == "---" || t == "..."
        }
        if (end < 0) return lines
        return lines.drop(end + 2)
    }

    private fun isFence(trimmed: String): Boolean =
        trimmed.startsWith("```") || trimmed.startsWith("~~~")

    private fun atxHeading(line: String): String? {
        val m = Regex("""^ {0,3}#{1,6}\s+(.*?)\s*#*\s*$""").matchEntire(line) ?: return null
        return m.groupValues[1].trim().takeIf { it.isNotEmpty() }
    }

    private fun isRule(trimmed: String): Boolean =
        trimmed.length >= 3 && Regex("""^([-*_])(\s*\1){2,}$""").matches(trimmed)

    private fun isLinkReference(trimmed: String): Boolean =
        Regex("""^ {0,3}\[[^\]]+\]:\s*\S+""").containsMatchIn(trimmed)

    private fun stripBlockPrefix(line: String): String {
        var s = line
        s = s.replace(Regex("""^\s{0,3}(>\s?)+"""), "")              // blockquote markers
        s = s.replace(Regex("""^\s{0,3}([-*+]|\d{1,3}[.)])\s+"""), "") // list markers
        s = s.replace(Regex("""^\[[ xX]\]\s+"""), "")                 // task checkbox
        return s
    }

    private val inlineRules = listOf(
        Regex("""!\[[^\]]*\]\([^)]*\)""") to "",                       // images
        Regex("""\[([^\]]+)\]\([^)]*\)""") to "$1",                    // [label](url)
        Regex("""\[([^\]]+)\]\[[^\]]*\]""") to "$1",                   // [label][ref]
        Regex("""\[\^[^\]]+\]""") to "",                               // footnote markers
        Regex("""<https?://[^>]+>""") to "",                           // autolinks
        Regex("""https?://\S+""") to "",                               // bare URLs
        Regex("""`+([^`]*)`+""") to "$1",                              // inline code
        Regex("""\*\*\*(.+?)\*\*\*""") to "$1",
        Regex("""\*\*(.+?)\*\*""") to "$1",
        Regex("""(?<![A-Za-z0-9])___(.+?)___(?![A-Za-z0-9])""") to "$1",
        Regex("""(?<![A-Za-z0-9])__(.+?)__(?![A-Za-z0-9])""") to "$1",
        Regex("""~~(.+?)~~""") to "$1",
        Regex("""\*(?!\s)(.+?)(?<!\s)\*""") to "$1",
        Regex("""(?<![A-Za-z0-9])_(?!\s)(.+?)(?<!\s)_(?![A-Za-z0-9])""") to "$1",
        Regex("""</?[A-Za-z][^>]*>""") to "",                           // inline HTML tags (not "< 2 >")
        Regex("""\\([\\`*_{}\[\]()#+\-.!>])""") to "$1",               // backslash escapes
    )

    private val entities = mapOf(
        "&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&apos;" to "'",
        "&#39;" to "'", "&nbsp;" to " ", "&mdash;" to "—", "&ndash;" to "–", "&hellip;" to "…",
    )

    private fun cleanInline(s: String): String {
        var x = s
        for ((re, rep) in inlineRules) x = re.replace(x, rep)
        for ((k, v) in entities) x = x.replace(k, v)
        x = x.replace(Regex("""[ \t]{2,}"""), " ")
        return x.trim()
    }

    private fun collapseBlank(s: String): String =
        s.replace(Regex("""\n[ \t]*\n(?:[ \t]*\n)+"""), "\n\n").trim()
}
