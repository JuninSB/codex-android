package local.codex.mobile.core

internal data class DiffLine(val old: Int?, val new: Int?, val text: String)

private val header = Regex("""^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@""")

internal fun parseDiffLines(source: String): List<DiffLine> {
    var before = 0
    var after = 0
    var inside = false
    return source.lineSequence().map { line ->
        val match = header.find(line)
        if (match != null) {
            before = match.groupValues[1].toIntOrNull() ?: 0
            after = match.groupValues[2].toIntOrNull() ?: 0
            inside = true
        } else if (line.startsWith("diff --git ")) inside = false
        when (if (inside) line.firstOrNull() else null) {
            '+' -> DiffLine(null, after++, line)
            '-' -> DiffLine(before++, null, line)
            ' ' -> DiffLine(before++, after++, line)
            else -> DiffLine(null, null, line)
        }
    }.toList()
}
