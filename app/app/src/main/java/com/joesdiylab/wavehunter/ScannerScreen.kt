package com.joesdiylab.wavehunter

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val Good = Color(0xFF6FE3B4)
private val Fair = Color(0xFFF2C46D)
private val Weak = Color(0xFFF08A7B)
private val Warn = Color(0xFFF2C46D)

@Composable
fun ScannerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Good,
            onPrimary = Color(0xFF00382A),
            background = Color(0xFF0E1512),
            onBackground = Color(0xFFDDE5E0),
            surface = Color(0xFF0E1512),
            onSurface = Color(0xFFDDE5E0),
            surfaceVariant = Color(0xFF1B2621),
            onSurfaceVariant = Color(0xFFA5B5AD),
            error = Weak,
            onError = Color(0xFF45100A),
        ),
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerScreen(
    state: ScannerState,
    onConnect: () -> Unit = {},
    onStart: (ScanKind) -> Unit = {},
    onStop: () -> Unit = {},
    onTab: (ScanKind) -> Unit = {},
    onFilter: (String) -> Unit = {},
    onDismissNotice: () -> Unit = {},
    onSaveBaseline: (ScanKind) -> Unit = {},
    onClearBaseline: (ScanKind) -> Unit = {},
    onChangesOnly: (Boolean) -> Unit = {},
    onCopycatsOnly: (Boolean) -> Unit = {},
    onExport: (ScanKind) -> Unit = {},
    onChannel: (Int) -> Unit = {},
) {
    KeepScreenOn(state.scanning != null)
    // The address of the row that was tapped, so its details stay up to date.
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var showOptions by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Wave Hunter", fontWeight = FontWeight.SemiBold) },
                actions = {
                    TextButton(
                        onClick = {
                            if (searchOpen) onFilter("")      // closing clears the filter
                            searchOpen = !searchOpen
                        },
                    ) { Text(if (searchOpen) "Close" else "Search") }
                    TextButton(onClick = { showOptions = true }) { Text("Options") }
                },
            )
        },
        bottomBar = { ScanBar(state, onStart, onStop) },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding().fillMaxSize()) {
            ConnectionStatus(state.connection, onConnect)
            state.notice?.let { NoticeRow(it, onDismissNotice) }

            PrimaryTabRow(selectedTabIndex = state.tab.ordinal) {
                ScanKind.entries.forEach { kind ->
                    val count = if (kind == ScanKind.WIFI) state.wifi.size else state.ble.size
                    Tab(
                        selected = state.tab == kind,
                        onClick = { onTab(kind) },
                        text = { Text(if (count > 0) "${kind.label} ($count)" else kind.label) },
                    )
                }
            }
            if (state.scanning == state.tab) LinearProgressIndicator(
                Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )

            if (searchOpen) {
                OutlinedTextField(
                    value = state.filter,
                    onValueChange = onFilter,
                    placeholder = { Text("Filter by name or address") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            val diffMode = state.changesOnly && state.hasBaseline(state.tab)
            if (state.tab == ScanKind.WIFI && state.copycatCount() > 0) {
                CopycatBanner(
                    count = state.copycatCount(),
                    // The filter acts on the normal list, so hide it in diff mode.
                    showFilter = !diffMode,
                    copycatsOnly = state.copycatsOnly,
                    onCopycatsOnly = onCopycatsOnly,
                )
            }

            if (!diffMode && !state.hasResults(state.tab)) {
                EmptyMessage(state)
            } else if (diffMode) {
                DiffList(state) { selected = it }
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(state.rows(state.tab), key = { it.key }) { row ->
                        ResultRow(row) { if (row.change != Change.MISSING) selected = row.key }
                    }
                }
            }
        }
    }

    if (showOptions) {
        val sheetState = rememberModalBottomSheetState()
        ModalBottomSheet(onDismissRequest = { showOptions = false }, sheetState = sheetState) {
            ScanOptions(
                state = state,
                onSaveBaseline = onSaveBaseline,
                onClearBaseline = onClearBaseline,
                onChangesOnly = onChangesOnly,
                onChannel = onChannel,
                onExport = { onExport(state.tab); showOptions = false },
            )
        }
    }

    selected?.let { address ->
        val wifi = state.wifi[address]?.item
        val ble = state.ble[address]?.item
        when {
            state.tab == ScanKind.WIFI && wifi != null -> WifiDetails(wifi) { selected = null }
            state.tab == ScanKind.BLE && ble != null -> BleDetails(ble) { selected = null }
        }
    }
}

@Composable
private fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}

/**
 * A slim one-line status when a board is connected (to leave room for the list),
 * and the fuller card only when something needs the person's attention.
 */
@Composable
private fun ConnectionStatus(connection: Connection, onConnect: () -> Unit) {
    if (connection is Connection.Ready) {
        val b = connection.board
        val bands = if (b.wifiBands.isEmpty()) "" else " · ${b.wifiBands.joinToString(" and ")} GHz"
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Good))
            Text(
                "${b.name} · ${b.chip} · fw ${b.firmware}$bands",
                Modifier.padding(start = 10.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        ConnectionCard(connection, onConnect)
    }
}

/** The slide-up panel holding the controls that used to crowd the Wi-Fi list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScanOptions(
    state: ScannerState,
    onSaveBaseline: (ScanKind) -> Unit,
    onClearBaseline: (ScanKind) -> Unit,
    onChangesOnly: (Boolean) -> Unit,
    onChannel: (Int) -> Unit,
    onExport: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Text(
            "Scan options",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        if (state.tab == ScanKind.WIFI) {
            ChannelPicker(
                channel = state.channel,
                show5GHz = state.supports5GHz(),
                enabled = state.scanning == null,
                onChannel = onChannel,
            )
        }
        CompareBar(state, onSaveBaseline, onClearBaseline, onChangesOnly)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Export the current ${state.tab.label} list as CSV",
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onExport, enabled = state.hasResults(state.tab)) { Text("Export") }
        }
    }
}

@Composable
private fun ConnectionCard(connection: Connection, onConnect: () -> Unit) {
    val title: String
    val detail: String
    var button: String? = "Try again"
    var color = Fair
    when (connection) {
        Connection.NoBoard -> {
            title = "No board connected"
            detail = "Plug the ESP32 into the phone with a USB-OTG cable."
            button = "Connect"
        }
        Connection.WaitingForPermission -> {
            title = "Waiting for permission"
            detail = "Tap OK when Android asks to use the USB device."
        }
        Connection.PermissionDenied -> {
            title = "USB access was not allowed"
            detail = "The app needs it to talk to the board."
            color = Weak
        }
        Connection.Connecting -> {
            title = "Connecting"
            detail = "Waiting for the board to answer."
            button = null
        }
        Connection.NoReply -> {
            title = "The board did not answer"
            detail = "Check that it runs the scanner firmware, and use the port marked USB."
            color = Weak
        }
        is Connection.Failed -> {
            title = "Connection problem"
            detail = connection.reason
            color = Weak
        }
        is Connection.Ready -> {
            val b = connection.board
            title = b.name
            val bands = if (b.wifiBands.isEmpty()) "" else ", ${b.wifiBands.joinToString(" and ")} GHz"
            detail = "${b.chip}, firmware ${b.firmware}$bands"
            button = null
            color = Good
        }
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(color))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            button?.let { TextButton(onClick = onConnect) { Text(it) } }
        }
    }
}

@Composable
private fun NoticeRow(text: String, onDismiss: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), color = Fair, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = onDismiss) { Text("Dismiss") }
    }
}

@Composable
private fun EmptyMessage(state: ScannerState) {
    val text = when {
        state.scanning == state.tab -> "Listening. The first results take a few seconds."
        state.scanning != null -> "A ${state.scanning.label} scan is running. Stop it to start another."
        state.board == null -> "Connect a board to start scanning."
        !state.canScan(state.tab) -> "This board can't do a ${state.tab.label} scan."
        else -> "Tap the button below to scan."
    }
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun channelLabel(channel: Int): String = when {
    channel == 0 -> "All channels"
    channel <= 13 -> "Channel $channel  ·  2.4 GHz"
    else -> "Channel $channel  ·  5 GHz"
}

/**
 * Lets you pin the Wi-Fi scan to one channel, or scan them all. The 5 GHz
 * channels only appear when a dual-band board (the ESP32-C5) is connected, since
 * a 2.4 GHz board (the S3) can't scan them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelPicker(channel: Int, show5GHz: Boolean, enabled: Boolean, onChannel: (Int) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val channels = channelOptions(show5GHz)
    ExposedDropdownMenuBox(
        expanded = open && enabled,
        onExpandedChange = { if (enabled) open = it },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        OutlinedTextField(
            value = channelLabel(channel),
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text("Wi-Fi channel") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open && enabled) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = open && enabled, onDismissRequest = { open = false }) {
            channels.forEach { c ->
                DropdownMenuItem(
                    text = { Text(channelLabel(c)) },
                    onClick = {
                        onChannel(c)
                        open = false
                    },
                )
            }
            if (!show5GHz) {
                DropdownMenuItem(
                    text = {
                        Text(
                            "5 GHz channels need an ESP32-C5",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    enabled = false,
                    onClick = {},
                )
            }
        }
    }
}

/**
 * A bar across the top of the list for the "What changed?" feature: save the
 * current scan, then the next scan marks what is new or gone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompareBar(
    state: ScannerState,
    onSave: (ScanKind) -> Unit,
    onClear: (ScanKind) -> Unit,
    onChangesOnly: (Boolean) -> Unit,
) {
    val kind = state.tab
    val counts = state.changeCounts(kind)
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        if (counts == null) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "No saved scan to compare with",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { onSave(kind) }, enabled = state.hasResults(kind)) {
                    Text("Save this scan")
                }
            }
        } else {
            val (fresh, gone) = counts
            val summary = if (fresh == 0 && gone == 0) "No changes from the saved scan"
            else listOfNotNull(
                fresh.takeIf { it > 0 }?.let { "$it new" },
                gone.takeIf { it > 0 }?.let { "$it gone" },
            ).joinToString(", ")
            Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Comparing with saved scan: $summary",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FilterChip(
                        selected = state.changesOnly,
                        onClick = { onChangesOnly(!state.changesOnly) },
                        label = { Text("Changes only") },
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { onSave(kind) }, enabled = state.hasResults(kind)) { Text("Resave") }
                    TextButton(onClick = { onClear(kind) }) { Text("Clear") }
                }
            }
        }
    }
}

/** The diff view: New devices, then Gone devices, each under its own heading. */
@Composable
private fun DiffList(state: ScannerState, onSelect: (String) -> Unit) {
    val (fresh, gone) = state.diff(state.tab)
    if (fresh.isEmpty() && gone.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                if (state.filter.isBlank()) "Nothing has changed since the saved scan."
                else "No changes match the filter.",
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        if (fresh.isNotEmpty()) {
            item(key = "head-new") { SectionHeader("New since the saved scan", fresh.size) }
            items(fresh, key = { "new-${it.key}" }) { ResultRow(it) { onSelect(it.key) } }
        }
        if (gone.isNotEmpty()) {
            item(key = "head-gone") { SectionHeader("Gone since the saved scan", gone.size) }
            items(gone, key = { "gone-${it.key}" }) { ResultRow(it) {} }
        }
    }
}

@Composable
private fun SectionHeader(text: String, count: Int) {
    Text(
        "$text ($count)",
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ResultRow(row: Row, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick).alpha(if (row.stale) 0.45f else 1f)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChangeBadge(row.change)
                    if (row.copycat) CopycatBadge()
                    Text(
                        row.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (row.titleKnown) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (row.titleKnown) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    row.line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.End) {
                if (row.rssi != null) {
                    SignalBars(row.rssi)
                    Text(
                        "${row.rssi} dBm",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "not seen now",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
    }
}

/** A small "New" or "Gone" tag shown when a scan is being compared. */
@Composable
private fun ChangeBadge(change: Change?) {
    val (text, color) = when (change) {
        Change.NEW -> "New" to Good
        Change.MISSING -> "Gone" to Weak
        else -> return
    }
    Box(
        Modifier.padding(end = 8.dp).clip(RoundedCornerShape(4.dp)).background(color)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.background,
        )
    }
}

/** A "Copycat" tag on a name advertised from more than one address. */
@Composable
private fun CopycatBadge() {
    Box(
        Modifier.padding(end = 8.dp).clip(RoundedCornerShape(4.dp)).background(Warn)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(
            "Copycat",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.background,
        )
    }
}

/**
 * A heads-up above the Wi-Fi list when one or more names come from two addresses.
 * It stays as a small one-line pill so it doesn't crowd out the list; tap it to
 * read the full explanation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CopycatBanner(
    count: Int,
    showFilter: Boolean,
    copycatsOnly: Boolean,
    onCopycatsOnly: (Boolean) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val label = if (count == 1) "1 copycat" else "$count copycats"
    val what = if (count == 1) "network name is" else "network names are"
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).background(Warn.copy(alpha = 0.22f))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "⚠ $label  ${if (expanded) "▴" else "▾"}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (showFilter) {
                FilterChip(
                    selected = copycatsOnly,
                    onClick = { onCopycatsOnly(!copycatsOnly) },
                    label = { Text("Copycats only") },
                )
            }
        }
        if (expanded) {
            Text(
                "$count $what coming from more than one radio. That is normal for a " +
                    "mesh or an extender, but it can also be a lookalike. Tagged rows " +
                    "below show every address.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/** Four bars. The number beside them says the same thing in text. */
@Composable
private fun SignalBars(rssi: Int) {
    val filled = when {
        rssi >= -55 -> 4
        rssi >= -67 -> 3
        rssi >= -80 -> 2
        else -> 1
    }
    val color = when (filled) {
        4, 3 -> Good
        2 -> Fair
        else -> Weak
    }
    Row(
        Modifier.clearAndSetSemantics { },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for (i in 1..4) {
            Box(
                Modifier.width(4.dp).height((4 + 3 * i).dp).clip(RoundedCornerShape(1.dp))
                    .background(if (i <= filled) color else MaterialTheme.colorScheme.surfaceVariant)
            )
        }
    }
}

/** Always on screen, so a running scan can always be stopped. */
@Composable
private fun ScanBar(state: ScannerState, onStart: (ScanKind) -> Unit, onStop: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        val modifier = Modifier.fillMaxWidth().navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp).height(52.dp)
        val running = state.scanning
        if (running != null) {
            Button(
                onClick = onStop,
                modifier = modifier,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text("Stop ${running.label} scan", fontWeight = FontWeight.SemiBold) }
        } else {
            Button(
                onClick = { onStart(state.tab) },
                enabled = state.canScan(state.tab),
                modifier = modifier,
            ) { Text("Start ${state.tab.label} scan", fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun WifiDetails(n: WifiNetwork, onClose: () -> Unit) = Details(
    title = n.ssid.ifBlank { "Hidden network" },
    rows = listOf(
        "Address (BSSID)" to n.bssid,
        "Band" to "${n.band} GHz",
        "Channel" to "${n.channel}",
        "Signal" to "${n.rssi} dBm",
        "Security" to n.security,
    ),
    onClose = onClose,
)

@Composable
private fun BleDetails(d: BleDevice, onClose: () -> Unit) = Details(
    title = d.name.ifBlank { "No name" },
    rows = buildList {
        add("Address" to d.address)
        add("Address type" to if (d.randomAddress) "Random (may change)" else "Public (fixed)")
        add("Signal" to "${d.rssi} dBm")
        d.beacon?.let {
            add("iBeacon UUID" to it.uuid)
            add("Major" to "${it.major}")
            add("Minor" to "${it.minor}")
        }
    },
    onClose = onClose,
)

@Composable
private fun Details(title: String, rows: List<Pair<String, String>>, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        title = { Text(title) },
        text = {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEach { (label, value) ->
                        Column {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(value, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        },
    )
}
