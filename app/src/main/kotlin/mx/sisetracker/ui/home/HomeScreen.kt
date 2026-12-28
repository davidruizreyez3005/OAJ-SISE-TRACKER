package mx.sisetracker.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.launch
import mx.sisetracker.R
import mx.sisetracker.core.CaseUrl
import mx.sisetracker.core.SiseDates
import mx.sisetracker.data.dates.CaseDate
import mx.sisetracker.data.settings.CaseSort
import mx.sisetracker.ui.components.CasesIllustration
import mx.sisetracker.ui.components.FeatureCard
import mx.sisetracker.ui.components.InfoChip
import mx.sisetracker.ui.components.MessageCard
import mx.sisetracker.ui.components.NewBadge
import mx.sisetracker.ui.components.ScreenTitle
import mx.sisetracker.ui.components.SearchField
import mx.sisetracker.ui.components.SectionLabel
import mx.sisetracker.ui.components.SiseCard
import mx.sisetracker.ui.components.StatusBarSpace
import mx.sisetracker.ui.components.StepRow
import mx.sisetracker.ui.components.cardNameLines
import mx.sisetracker.ui.components.dateLine
import mx.sisetracker.ui.components.dateTitle
import mx.sisetracker.ui.components.dateWhen
import mx.sisetracker.ui.components.isSoon
import mx.sisetracker.ui.components.portalErrorText
import mx.sisetracker.ui.components.rememberNotificationPermission
import mx.sisetracker.ui.components.rememberPasteCaseLink
import mx.sisetracker.ui.theme.LocalBrandColors

/**
 * "Mis expedientes": the next date, one box to find a saved case, the cases
 * with news first, then the imported links still to load and the rest, and
 * the archived ones folded at the end.
 */
@Composable
fun HomeScreen(
    onSearchClick: () -> Unit,
    onOpenCase: (neun: String) -> Unit,
    onSearchAcuerdos: (query: String) -> Unit = {},
    onCaseLinkFound: (CaseUrl) -> Unit = {},
    viewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notifications = rememberNotificationPermission()
    var showArchived by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val pasteLink = rememberPasteCaseLink(snackbarHostState, onCaseLinkFound)

    val message = state.message?.let { message ->
        when (message) {
            HomeMessage.PendingNotFound -> stringResource(R.string.home_pending_not_found_message)
            is HomeMessage.PendingRemoved -> stringResource(R.string.home_pending_removed, message.item.expediente)
            is HomeMessage.Failed -> portalErrorText(message.error, message.location)
        }
    }
    val undo = stringResource(R.string.action_undo)
    // Shown in the screen's scope: clearing the message changes this effect's
    // key, which would cancel a snackbar shown from the effect itself.
    val scope = rememberCoroutineScope()
    LaunchedEffect(state.message) {
        val shown = state.message
        if (message != null && shown != null) {
            viewModel.onMessageShown()
            scope.launch {
                if (shown is HomeMessage.PendingRemoved) {
                    val result = snackbarHostState.showSnackbar(message, actionLabel = undo, duration = SnackbarDuration.Short)
                    if (result == SnackbarResult.ActionPerformed) viewModel.onRestorePending(shown.item)
                } else {
                    snackbarHostState.showSnackbar(message)
                }
            }
        }
    }
    LaunchedEffect(state.openCase) {
        state.openCase?.let { neun ->
            viewModel.onCaseOpened()
            onOpenCase(neun)
        }
    }

    Scaffold(
        topBar = { StatusBarSpace() },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        if (!state.loaded) return@Scaffold
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "title") {
                ScreenTitle(stringResource(R.string.home_title), subtitle = homeSummary(state)) {
                    if (!state.isEmpty) {
                        IconButton(onClick = pasteLink) {
                            Icon(
                                painterResource(R.drawable.ic_content_paste),
                                contentDescription = stringResource(R.string.search_paste_link),
                            )
                        }
                    }
                    if (state.savedCount > 0) {
                        IconButton(onClick = { onSearchAcuerdos("") }) {
                            Icon(
                                painterResource(R.drawable.ic_find_in_page),
                                contentDescription = stringResource(R.string.acuerdo_search_title),
                            )
                        }
                    }
                }
            }
            if (state.isEmpty) {
                item(key = "empty") { EmptyHome(onSearchClick = onSearchClick, onPasteLink = pasteLink) }
                return@LazyColumn
            }
            val soonest = state.soonest
            val nextDate = soonest?.nextDate
            if (soonest != null && nextDate != null && !state.isFiltering) {
                item(key = "next-date") {
                    NextDateCard(
                        case = soonest,
                        date = nextDate,
                        today = state.today,
                        onClick = { onOpenCase(soonest.summary.case.neun) },
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .animateItem(),
                    )
                }
            }
            if (state.suggestNotifications && !notifications.granted) {
                item(key = "notifications") {
                    MessageCard(
                        text = stringResource(R.string.notifications_prompt),
                        icon = rememberVectorPainter(Icons.Filled.Notifications),
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .animateItem(),
                    ) {
                        Row {
                            TextButton(onClick = notifications.request) {
                                Text(stringResource(R.string.notifications_allow))
                            }
                            TextButton(onClick = viewModel::onDismissNotificationPrompt) {
                                Text(stringResource(R.string.action_not_now))
                            }
                        }
                    }
                }
            }
            item(key = "find") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SearchField(
                        value = state.filter,
                        onValueChange = viewModel::onFilterChange,
                        label = stringResource(R.string.home_filter),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    AnimatedVisibility(visible = state.savedCount > 0 && state.filter.trim().length >= MIN_TEXT_QUERY) {
                        SearchTextRow(state.filter.trim(), onClick = { onSearchAcuerdos(state.filter.trim()) })
                    }
                    if (state.savedCount > 0) {
                        ListChips(
                            state = state,
                            onSort = viewModel::onSortChange,
                            onNewOnly = viewModel::onNewOnlyChange,
                            onLabel = viewModel::onLabelFilter,
                        )
                    }
                }
            }
            if (state.withNews.isNotEmpty()) {
                section("news") { stringResource(R.string.home_filter_new) }
                cases(state.withNews, state.today, onOpenCase)
            }
            if (state.pending.isNotEmpty()) {
                item(key = "pending-section") {
                    Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp)) {
                        SectionLabel(pluralStringResource(R.plurals.home_pending_section, state.pending.size, state.pending.size))
                        Text(
                            stringResource(R.string.home_pending_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(state.pending, key = { "pending:${it.caseUrl}" }, contentType = { "pending" }) { item ->
                    PendingCard(
                        item = item,
                        loading = state.loadingPending == item.caseUrl,
                        onClick = { viewModel.onOpenPending(item) },
                        onRemove = { viewModel.onRemovePending(item) },
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .animateItem(),
                    )
                }
            }
            if (state.rest.isNotEmpty()) {
                // One plain list needs no heading.
                if (state.withNews.isNotEmpty() || state.pending.isNotEmpty()) {
                    section("rest") {
                        stringResource(if (state.withNews.isNotEmpty()) R.string.home_rest_section else R.string.home_saved_section)
                    }
                }
                cases(state.rest, state.today, onOpenCase)
            }
            if (state.archived.isNotEmpty()) {
                // What the user types is looked for here too, so a match shows without unfolding.
                val open = showArchived || state.filter.isNotBlank()
                item(key = "archived", contentType = "archived") {
                    ArchivedHeader(
                        count = state.archived.size,
                        open = open,
                        onClick = { showArchived = !showArchived },
                        modifier = Modifier.animateItem(),
                    )
                }
                if (open) cases(state.archived, state.today, onOpenCase)
            }
            if (state.isFiltering && state.cases.isEmpty() && state.archived.isEmpty() && state.pending.isEmpty()) {
                item(key = "no-match") {
                    Text(
                        stringResource(R.string.home_filter_no_match),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                    )
                }
            }
        }
    }
}

/** "Archivados (3)": shows or folds them. */
@Composable
private fun ArchivedHeader(count: Int, open: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_archive), contentDescription = null, tint = colors.secondary, modifier = Modifier.size(20.dp))
        SectionLabel(
            stringResource(R.string.home_archived_section, count),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp),
        )
        Icon(
            if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = stringResource(if (open) R.string.action_collapse else R.string.action_expand),
            tint = colors.onSurfaceVariant,
        )
    }
}

/** "3 expedientes · 2 acuerdos nuevos", or nothing before the first case. */
@Composable
private fun homeSummary(state: HomeUiState): String? {
    if (state.savedCount == 0) return null
    val cases = pluralStringResource(R.plurals.home_stat_cases, state.activeCount, state.activeCount)
    val news = if (state.unseenTotal > 0) {
        pluralStringResource(R.plurals.home_stat_new, state.unseenTotal, state.unseenTotal)
    } else {
        stringResource(R.string.home_stat_none)
    }
    return "$cases · $news"
}

private fun LazyListScope.section(key: String, title: @Composable () -> String) {
    item(key = "section:$key", contentType = "section") {
        SectionLabel(
            title(),
            modifier = Modifier
                .padding(start = 20.dp, end = 20.dp, top = 8.dp)
                .animateItem(),
        )
    }
}

private fun LazyListScope.cases(cases: List<HomeCase>, today: LocalDate, onOpenCase: (String) -> Unit) {
    items(cases, key = { it.summary.case.neun }, contentType = { "case" }) { case ->
        CaseCard(
            case = case,
            today = today,
            onClick = { onOpenCase(case.summary.case.neun) },
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .animateItem(),
        )
    }
}

/** The next date within a week, in guinda: what the user can least afford to miss. */
@Composable
private fun NextDateCard(case: HomeCase, date: CaseDate, today: LocalDate, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val brand = LocalBrandColors.current
    val summary = case.summary
    FeatureCard(onClick = onClick, modifier = modifier) {
        Text(dateTitle(date), style = MaterialTheme.typography.labelLarge, color = brand.goldOnFeature)
        Text(
            dateWhen(LocalResources.current, date, today).replaceFirstChar { it.titlecase(Locale.ROOT) },
            style = MaterialTheme.typography.headlineSmall,
            color = brand.onFeature,
        )
        Text(
            listOfNotNull(summary.case.expediente, summary.label?.takeIf { it.isNotEmpty() }, summary.case.organoName).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = brand.onFeatureVariant,
            maxLines = cardNameLines(),
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** While something's typed: the same words, searched in the acuerdos' text. */
@Composable
private fun SearchTextRow(query: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 28.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_find_in_page), contentDescription = null, tint = colors.primary)
        Text(
            stringResource(R.string.home_search_text, query),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.primary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        )
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.primary)
    }
}

/** Sort order, "Con acuerdos nuevos" and the user's labels, in one scrolling row. */
@Composable
private fun ListChips(
    state: HomeUiState,
    onSort: (CaseSort) -> Unit,
    onNewOnly: (Boolean) -> Unit,
    onLabel: (String?) -> Unit,
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        item(key = "sort") {
            var open by remember { mutableStateOf(false) }
            Box {
                AssistChip(
                    onClick = { open = true },
                    label = { Text(stringResource(R.string.home_sort, stringResource(state.sort.labelRes()))) },
                    trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
                )
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    CaseSort.entries.forEach { sort ->
                        DropdownMenuItem(
                            text = { Text(stringResource(sort.labelRes())) },
                            leadingIcon = {
                                if (sort == state.sort) Icon(Icons.Filled.Check, contentDescription = null)
                            },
                            onClick = {
                                open = false
                                onSort(sort)
                            },
                        )
                    }
                }
            }
        }
        // By recent activity the news are already grouped on top.
        if (state.newOnly || (state.unseenTotal > 0 && state.sort != CaseSort.ACTIVITY)) {
            item(key = "new") {
                FilterChip(
                    selected = state.newOnly,
                    onClick = { onNewOnly(!state.newOnly) },
                    label = { Text(stringResource(R.string.home_filter_new)) },
                    leadingIcon = if (state.newOnly) {
                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    } else {
                        null
                    },
                )
            }
        }
        items(state.labels, key = { "label:$it" }) { label ->
            FilterChip(
                selected = state.labelFilter == label,
                onClick = { onLabel(label) },
                label = { Text(label) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_label), contentDescription = null, modifier = Modifier.size(18.dp)) },
            )
        }
    }
}

private fun CaseSort.labelRes(): Int = when (this) {
    CaseSort.ACTIVITY -> R.string.home_sort_activity
    CaseSort.HEARING -> R.string.home_sort_hearing
    CaseSort.EXPEDIENTE -> R.string.home_sort_expediente
    CaseSort.ORGANO -> R.string.home_sort_organo
    CaseSort.ADDED -> R.string.home_sort_added
}

/** An imported link: what the link itself says, until a tap loads the case. */
@Composable
private fun PendingCard(
    item: PendingItem,
    loading: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    SiseCard(onClick = if (loading) null else onClick, contentPadding = 0.dp, modifier = modifier) {
        Row(modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.expediente, style = MaterialTheme.typography.titleLarge)
                item.tipoAsuntoName?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = colors.secondary) }
                Text(
                    item.organoName ?: stringResource(R.string.search_organo_number, item.organismoId),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = cardNameLines(),
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    when {
                        loading -> {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text(
                                stringResource(R.string.home_pending_loading),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                        item.notFound -> Text(
                            stringResource(R.string.home_pending_not_found),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.error,
                        )
                        else -> Text(
                            stringResource(R.string.home_pending_chip),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.primary,
                        )
                    }
                }
            }
            IconButton(onClick = onRemove, enabled = !loading) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.home_pending_remove, item.expediente),
                    tint = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CaseCard(case: HomeCase, today: LocalDate, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val summary = case.summary
    val colors = MaterialTheme.colorScheme
    val brand = LocalBrandColors.current
    SiseCard(
        onClick = onClick,
        container = if (summary.unseenCount > 0) brand.newTint else brand.card,
        modifier = modifier,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(summary.case.expediente, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (summary.unseenCount > 0) {
                    NewBadge(pluralStringResource(R.plurals.home_unseen, summary.unseenCount, summary.unseenCount))
                }
            }
            Text(summary.case.tipoAsuntoName, style = MaterialTheme.typography.labelLarge, color = colors.secondary)
            Text(
                summary.case.organoName,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = cardNameLines(),
                overflow = TextOverflow.Ellipsis,
            )
        }
        case.nextDate?.let { DateFact(it, today) }
        val latest = summary.latestPublicacion
        Text(
            if (latest != null) {
                pluralStringResource(R.plurals.preview_acuerdos, summary.acuerdoCount, summary.acuerdoCount) + " · " +
                    stringResource(R.string.home_latest_acuerdo, SiseDates.formatSpan(latest))
            } else {
                stringResource(R.string.home_no_acuerdos)
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        summary.label?.takeIf { it.isNotEmpty() }?.let { label ->
            InfoChip(
                label,
                icon = painterResource(R.drawable.ic_label),
                container = colors.secondaryContainer,
                content = colors.onSecondaryContainer,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** The next date, in gold when it's within a week. */
@Composable
private fun DateFact(date: CaseDate, today: LocalDate, modifier: Modifier = Modifier) {
    val soon = isSoon(date.fecha, today)
    val colors = MaterialTheme.colorScheme
    val color = if (soon) colors.secondary else colors.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Icon(painterResource(R.drawable.ic_event), contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Text(
            dateLine(date, today),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (soon) FontWeight.SemiBold else null,
            color = color,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

/** No saved cases yet: a drawing, what to do, and how the app works. */
@Composable
private fun EmptyHome(onSearchClick: () -> Unit, onPasteLink: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CasesIllustration()
        Text(
            stringResource(R.string.home_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.home_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onSearchClick, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)) {
            Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.home_search_button), modifier = Modifier.padding(start = 8.dp))
        }
        TextButton(onClick = onPasteLink, modifier = Modifier.padding(top = 4.dp)) {
            Icon(painterResource(R.drawable.ic_content_paste), contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.search_paste_link), modifier = Modifier.padding(start = 8.dp))
        }
        Spacer(Modifier.height(20.dp))
        SiseCard {
            Text(stringResource(R.string.home_how_title), style = MaterialTheme.typography.titleMedium)
            StepRow(1, stringResource(R.string.home_how_1), modifier = Modifier.padding(top = 4.dp))
            StepRow(2, stringResource(R.string.home_how_2))
            StepRow(3, stringResource(R.string.home_how_3))
        }
        Text(
            stringResource(R.string.home_restore_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}

/** Full-text search takes words of at least two letters. */
private const val MIN_TEXT_QUERY = 2
