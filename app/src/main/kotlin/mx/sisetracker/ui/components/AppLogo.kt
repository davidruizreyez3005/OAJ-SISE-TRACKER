package mx.sisetracker.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import mx.sisetracker.R

/** The launcher icon, drawn from its own layers. Decorative: the app's name is always beside it. */
@Composable
fun AppLogo(size: Dp, modifier: Modifier = Modifier) {
    Box(modifier = modifier.size(size).clip(RoundedCornerShape(percent = 26)), contentAlignment = Alignment.Center) {
        // Launchers show the middle 72 of an adaptive icon's 108 units.
        val layer = Modifier.requiredSize(size * 1.5f)
        Image(painterResource(R.drawable.ic_launcher_background), contentDescription = null, modifier = layer)
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = layer)
    }
}
