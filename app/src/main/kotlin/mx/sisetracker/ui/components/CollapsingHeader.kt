package mx.sisetracker.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt

/**
 * A header that scrolls away before the lists under it, and comes back when
 * they reach their top. Put [connection] on the parent of both. The offset is
 * read only while laying out, so scrolling doesn't recompose anything.
 */
@Stable
class CollapsingHeaderState(initialOffset: Float = 0f) {
    /** How far the header has scrolled up, in px: 0 to minus its height. */
    var offset by mutableFloatStateOf(initialOffset)
        private set
    private var height by mutableIntStateOf(0)

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
            if (available.y < 0) consume(available.y) else Offset.Zero

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
            if (available.y > 0) consume(available.y) else Offset.Zero
    }

    private fun consume(delta: Float): Offset {
        val before = offset
        offset = (before + delta).coerceIn(-height.toFloat(), 0f)
        return Offset(0f, offset - before)
    }

    /** Lays the header out at its full height, showing only what hasn't scrolled away. */
    internal fun Modifier.collapse(): Modifier = clipToBounds().layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        height = placeable.height
        val shift = offset.coerceAtLeast(-placeable.height.toFloat()).roundToInt()
        layout(placeable.width, placeable.height + shift) { placeable.place(0, shift) }
    }

    companion object {
        val Saver = Saver<CollapsingHeaderState, Float>(save = { it.offset }, restore = { CollapsingHeaderState(it) })
    }
}

@Composable
fun rememberCollapsingHeaderState(): CollapsingHeaderState =
    rememberSaveable(saver = CollapsingHeaderState.Saver) { CollapsingHeaderState() }

/** The header itself. It can also be dragged: with nothing to scroll of its own, it passes the drag on. */
@Composable
fun CollapsingHeader(state: CollapsingHeaderState, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .then(with(state) { Modifier.collapse() })
            .verticalScroll(rememberScrollState()),
        content = content,
    )
}
