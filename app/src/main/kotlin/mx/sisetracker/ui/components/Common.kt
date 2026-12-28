package mx.sisetracker.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import mx.sisetracker.R
import mx.sisetracker.core.PageField
import mx.sisetracker.core.PageSection
import mx.sisetracker.core.ParseLocation
import mx.sisetracker.data.net.PortalError

@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
    }
}

/** Whether a [MessageCard] informs or reports a failure. */
enum class MessageTone { INFO, ERROR }

/** A short message in a card, led by an icon, with optional actions below it. */
@Composable
fun MessageCard(
    text: String,
    modifier: Modifier = Modifier,
    tone: MessageTone = MessageTone.INFO,
    icon: Painter? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (tone) {
        MessageTone.INFO -> colors.surfaceContainerLow to colors.onSurface
        MessageTone.ERROR -> colors.errorContainer to colors.onErrorContainer
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
    ) {
        // Buttons bring their own space below them.
        Row(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = if (actions != null) 4.dp else 14.dp)) {
            Icon(
                icon ?: rememberVectorPainter(if (tone == MessageTone.ERROR) Icons.Filled.Warning else Icons.Filled.Info),
                contentDescription = null,
                tint = if (tone == MessageTone.ERROR) colors.error else colors.primary,
                modifier = Modifier.padding(end = 12.dp, top = 2.dp),
            )
            Column {
                Text(text, style = MaterialTheme.typography.bodyMedium)
                // Aligned with the text, not with the button's own padding.
                if (actions != null) Box(Modifier.offset(x = (-12).dp)) { actions() }
            }
        }
    }
}

@StringRes
fun PortalError.messageRes(): Int = when (this) {
    PortalError.NETWORK -> R.string.error_network
    PortalError.BUSY -> R.string.error_busy
    PortalError.SECURE_CONNECTION -> R.string.error_secure_connection
    PortalError.SERVER -> R.string.error_server
    PortalError.UNEXPECTED_PAGE -> R.string.error_unexpected_page
}

/**
 * The error's message, plus where the page broke when it didn't parse
 * ("Dónde: Acuerdos, fila 16, fecha de publicación"), so a screenshot says
 * what to fix. The location never contains case text.
 */
@Composable
fun portalErrorText(error: PortalError, location: ParseLocation?): String {
    val message = stringResource(error.messageRes())
    if (location == null) return message
    val parts = buildList {
        add(stringResource(location.section.labelRes()))
        location.row?.let { add(stringResource(R.string.error_location_row, it)) }
        location.field?.let { add(stringResource(it.labelRes())) }
    }
    return message + "\n" + stringResource(R.string.error_location, parts.joinToString(", "))
}

@StringRes
private fun PageSection.labelRes(): Int = when (this) {
    PageSection.CASE_PAGE -> R.string.error_section_case_page
    PageSection.ACUERDOS -> R.string.error_section_acuerdos
    PageSection.RESOLUCIONES -> R.string.error_section_resoluciones
    PageSection.ASUNTOS_RELACIONADOS -> R.string.error_section_relacionados
    PageSection.SINTESIS -> R.string.error_section_sintesis
    PageSection.SEARCH_FORM -> R.string.error_section_search_form
    PageSection.ORGANO_LIST -> R.string.error_section_organo_list
}

@StringRes
private fun PageField.labelRes(): Int = when (this) {
    PageField.STRUCTURE -> R.string.error_field_structure
    PageField.NEUN -> R.string.error_field_neun
    PageField.EXPEDIENTE -> R.string.error_field_expediente
    PageField.CELL_COUNT -> R.string.error_field_cell_count
    PageField.FECHA_AUTO -> R.string.error_field_fecha_auto
    PageField.FECHA_PUBLICACION -> R.string.error_field_fecha_publicacion
    PageField.SINTESIS_LINK -> R.string.error_field_sintesis_link
    PageField.SINTESIS_TEXT -> R.string.error_field_sintesis_text
    PageField.FECHA_INGRESO -> R.string.error_field_fecha_ingreso
    PageField.FECHA_RELACION -> R.string.error_field_fecha_relacion
    PageField.TIPO_ASUNTO -> R.string.error_field_tipo_asunto
}
