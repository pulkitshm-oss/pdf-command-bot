package com.local.pdfbot

sealed interface PdfCommand {
    data class Split(val pages: List<Int>) : PdfCommand
    data class Remove(val pages: List<Int>) : PdfCommand
    data class Rotate(val degrees: Int, val pages: List<Int>?) : PdfCommand
    data class Compress(val quality: Float) : PdfCommand
    data object Reverse : PdfCommand
    data object StripMetadata : PdfCommand
}

object CommandParser {
    private val stepSplit = Regex("""\b(?:then|and then)\b|;""")
    private val rangeToken = Regex("""(\d+)\s*(?:-|to)\s*(\d+)|(\d+)""")

    fun parse(input: String): List<PdfCommand> =
        input.lowercase().split(stepSplit).mapNotNull { raw ->
            val step = raw.trim()
            val pages = parsePages(step)
            when {
                step.startsWith("split") || step.startsWith("keep") || step.startsWith("extract") ->
                    pages.takeIf { it.isNotEmpty() }?.let(PdfCommand::Split)
                step.startsWith("remove") || step.startsWith("delete") || step.startsWith("drop") ->
                    pages.takeIf { it.isNotEmpty() }?.let(PdfCommand::Remove)
                step.startsWith("rotate") -> {
                    val deg = Regex("""\b(90|180|270)\b""").find(step)?.value?.toInt() ?: 90
                    val target = step.substringBefore("by").let(::parsePages).filter { it != deg }
                    PdfCommand.Rotate(deg, target.ifEmpty { null })
                }
                step.startsWith("compress") || step.startsWith("shrink") -> {
                    val pct = Regex("""(\d{1,3})\s*%""").find(step)?.groupValues?.get(1)?.toIntOrNull()
                    val q = when {
                        pct != null -> (pct.coerceIn(15, 95)) / 100f
                        "low" in step || "small" in step -> 0.40f
                        "high" in step -> 0.85f
                        else -> 0.65f
                    }
                    PdfCommand.Compress(q)
                }
                "reverse" in step -> PdfCommand.Reverse
                "metadata" in step || "clean info" in step -> PdfCommand.StripMetadata
                else -> null
            }
        }

    private fun parsePages(text: String): List<Int> =
        rangeToken.findAll(text).flatMap { m ->
            val start = m.groupValues[1].toIntOrNull()
            val end = m.groupValues[2].toIntOrNull()
            val single = m.groupValues[3].toIntOrNull()
            when {
                start != null && end != null -> if (start <= end) (start..end) else (start downTo end)
                single != null -> listOf(single)
                else -> emptyList()
            }
        }.filter { it > 0 }.distinct().toList()
}
