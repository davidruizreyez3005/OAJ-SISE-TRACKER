package mx.sisetracker.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import mx.sisetracker.data.db.SnippetMarkers

/** The snippet on one line, with the matched words bold on a gold tint. */
fun highlightedSnippet(snippet: String, color: Color, background: Color): AnnotatedString = buildAnnotatedString {
    var rest = snippet.replace('\n', ' ')
    while (rest.isNotEmpty()) {
        val start = rest.indexOf(SnippetMarkers.START)
        if (start < 0) {
            append(rest)
            break
        }
        append(rest.substring(0, start))
        val end = rest.indexOf(SnippetMarkers.END, start + 1).takeIf { it >= 0 } ?: rest.length
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = color, background = background)) {
            append(rest.substring(start + 1, end))
        }
        rest = if (end < rest.length) rest.substring(end + 1) else ""
    }
}
