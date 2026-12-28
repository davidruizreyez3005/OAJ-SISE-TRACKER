package mx.sisetracker.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mx.sisetracker.R

/**
 * Literata (SIL Open Font License, see assets/licenses), a serif made for
 * long reading on screens. Bundled and subset to Spanish, so nothing is
 * downloaded and it looks the same on every phone.
 */
val Literata = FontFamily(
    Font(R.font.literata_regular, FontWeight.Normal),
    Font(R.font.literata_semibold, FontWeight.SemiBold),
)

/** Literata's display cut, finer at large sizes: screen titles and expediente numbers. */
val LiterataDisplay = FontFamily(Font(R.font.literata_display, FontWeight.SemiBold))

private val base = Typography()

/**
 * Material's type scale with Literata for titles and expediente numbers, and
 * the system sans-serif for everything small. [ReadingStyle] is the síntesis.
 */
val SiseTypography = base.copy(
    displayLarge = base.displayLarge.copy(fontFamily = LiterataDisplay, fontWeight = FontWeight.SemiBold),
    displayMedium = base.displayMedium.copy(fontFamily = LiterataDisplay, fontWeight = FontWeight.SemiBold),
    displaySmall = base.displaySmall.copy(fontFamily = LiterataDisplay, fontWeight = FontWeight.SemiBold),
    headlineLarge = base.headlineLarge.copy(fontFamily = LiterataDisplay, fontWeight = FontWeight.SemiBold),
    headlineMedium = base.headlineMedium.copy(fontFamily = LiterataDisplay, fontWeight = FontWeight.SemiBold),
    headlineSmall = base.headlineSmall.copy(fontFamily = LiterataDisplay, fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontFamily = LiterataDisplay, fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
)

/** The síntesis: Literata with generous leading; the reader's text size scales it. */
val ReadingStyle = base.bodyLarge.copy(fontFamily = Literata, fontSize = 17.sp, lineHeight = 28.sp, letterSpacing = 0.sp)

/** Softer corners than Material's defaults: cards 16 dp, sheets 28 dp. */
val SiseShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)
