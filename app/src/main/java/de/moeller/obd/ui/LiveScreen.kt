package de.moeller.obd.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.moeller.obd.App
import de.moeller.obd.dashboard.DashWidget
import de.moeller.obd.dashboard.Dashboard
import de.moeller.obd.dashboard.WidgetStyle
import de.moeller.obd.dashboard.toJsonString
import de.moeller.obd.history.HistoryEntry
import de.moeller.obd.history.HistoryType
import de.moeller.obd.obd.Pids
import de.moeller.obd.session.ConnState
import de.moeller.obd.session.LiveSample
import de.moeller.obd.session.LiveSources
import de.moeller.obd.session.SourceMeta
import org.json.JSONObject
import kotlin.math.roundToInt

private const val COLS = 4

val widgetPalette: List<Long> = listOf(
    0, 0xFFFFCC33, 0xFF1E88E5, 0xFF00897B, 0xFF43A047, 0xFFFB8C00, 0xFFE53935, 0xFFD81B60, 0xFF8E24AA, 0xFF9E9E9E
)

@Composable
fun LiveScreen() {
    val app = App.instance
    val session = app.session
    val state by session.state.collectAsState()
    val live by session.live.collectAsState()
    val running by session.liveRunning.collectAsState()
    val version by app.dashboards.version.collectAsState()
    val activeId by app.profiles.activeId.collectAsState()
    val profileId = activeId ?: return
    val connected = state is ConnState.Connected

    var boards by remember(profileId, version) { mutableStateOf(app.dashboards.get(profileId)) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    if (page >= boards.size) page = 0
    var edit by remember { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf<String?>(null) }
    var configure by remember { mutableStateOf<DashWidget?>(null) }
    var renamePage by remember { mutableStateOf(false) }
    val board = boards.getOrNull(page)

    fun commit(newBoards: List<Dashboard>) {
        boards = newBoards
        app.dashboards.set(profileId, newBoards)
    }

    fun updateBoard(b: Dashboard) = commit(boards.toMutableList().also { it[page] = b })

    // Bei Seitenwechsel oder geänderten Anzeigen die Abfrage neu starten
    LaunchedEffect(page, board?.widgets?.map { it.source }) {
        if (running && board != null) session.startLive(board.widgets.map { it.source })
    }

    Column(Modifier.fillMaxSize()) {
        if (boards.size > 1 || edit) {
            ScrollableTabRow(selectedTabIndex = page, edgePadding = 8.dp) {
                boards.forEachIndexed { i, b -> Tab(page == i, { page = i }, text = { Text(b.name) }) }
                if (edit) Tab(false, {
                    commit(boards + Dashboard(name = "Seite ${boards.size + 1}", widgets = emptyList()))
                    page = boards.size - 1
                }, text = { Text("+ Seite") })
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (!edit) {
                if (!running) Button(onClick = { board?.let { session.startLive(it.widgets.map { w -> w.source }) } }, enabled = connected) {
                    Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Start")
                } else Button(onClick = { session.stopLive() }) {
                    Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(4.dp)); Text("Stopp")
                }
                OutlinedButton(onClick = { snapshot = boards.toJsonString(); edit = true }) {
                    Icon(Icons.Filled.Edit, null); Spacer(Modifier.width(4.dp)); Text("Anpassen")
                }
            } else {
                Button(onClick = {
                    edit = false
                    val before = snapshot
                    if (before != null && before != boards.toJsonString()) {
                        app.history.add(
                            HistoryEntry(
                                profileId = profileId, type = HistoryType.DASHBOARD, title = "Live-Ansicht angepasst",
                                lines = boards.map { "${it.name}: ${it.widgets.size} Anzeigen" },
                                restore = JSONObject().put("profileId", profileId).put("json", before)
                            )
                        )
                    }
                }) { Icon(Icons.Filled.Check, null); Spacer(Modifier.width(4.dp)); Text("Fertig") }
                OutlinedButton(onClick = {
                    val b = board ?: return@OutlinedButton
                    val bottom = b.widgets.maxOfOrNull { it.y + it.h } ?: 0
                    val w = DashWidget(source = "010C", style = WidgetStyle.GAUGE, x = 0, y = bottom)
                    updateBoard(b.copy(widgets = b.widgets + w))
                    configure = w
                }) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(4.dp)); Text("Anzeige") }
                TextButton(onClick = { renamePage = true }) { Text("Seite …") }
            }
        }
        if (!connected && !edit) Text("Zum Starten zuerst unter „Verbindung“ verbinden.", Modifier.padding(horizontal = 12.dp),
            style = MaterialTheme.typography.bodySmall)
        if (edit) Text("Anzeigen ziehen zum Verschieben, Ecke unten rechts ziehen zum Vergrößern, antippen zum Einstellen.",
            Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall)

        if (board != null) DashboardCanvas(
            board = board, edit = edit, live = live,
            onMove = { updated -> updateBoard(board.copy(widgets = board.widgets.map { if (it.id == updated.id) updated else it })) },
            onTap = { configure = it }
        )
    }

    configure?.let { w ->
        WidgetConfigDialog(
            initial = w,
            onDismiss = { configure = null },
            onSave = { nw ->
                board?.let { b -> updateBoard(b.copy(widgets = b.widgets.map { if (it.id == nw.id) nw else it })) }
                configure = null
            },
            onDelete = {
                board?.let { b -> updateBoard(b.copy(widgets = b.widgets.filterNot { it.id == w.id })) }
                configure = null
            }
        )
    }

    if (renamePage && board != null) {
        var name by remember { mutableStateOf(board.name) }
        AlertDialog(
            onDismissRequest = { renamePage = false },
            title = { Text("Seite bearbeiten") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    if (boards.size > 1) TextButton(onClick = {
                        commit(boards.filterIndexed { i, _ -> i != page }); page = 0; renamePage = false
                    }) { Text("Seite löschen", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { updateBoard(board.copy(widgets = Dashboard.defaults()[0].widgets)); renamePage = false }) {
                        Text("Auf Standard-Anzeigen zurücksetzen")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { updateBoard(board.copy(name = name.ifBlank { board.name })); renamePage = false }) { Text("Speichern") } },
            dismissButton = { TextButton(onClick = { renamePage = false }) { Text("Abbrechen") } }
        )
    }
}

@Composable
private fun DashboardCanvas(
    board: Dashboard, edit: Boolean, live: Map<String, LiveSample>,
    onMove: (DashWidget) -> Unit, onTap: (DashWidget) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 6.dp)) {
        val density = LocalDensity.current
        val cell = maxWidth / COLS
        val row = cell / 2
        val cellPx = with(density) { cell.toPx() }
        val rowPx = with(density) { row.toPx() }
        val rows = (board.widgets.maxOfOrNull { it.y + it.h } ?: 0) + if (edit) 6 else 1
        Box(Modifier.fillMaxWidth().height(row * rows)) {
            if (edit) Canvas(Modifier.fillMaxSize()) {
                val c = Color.Gray.copy(alpha = 0.15f)
                for (i in 0..COLS) drawLine(c, Offset(i * cellPx, 0f), Offset(i * cellPx, size.height))
                for (j in 0..rows) drawLine(c, Offset(0f, j * rowPx), Offset(size.width, j * rowPx))
            }
            for (w in board.widgets) key(w.id) {
                WidgetBox(w, edit, live[w.source], cellPx, rowPx, onMove, onTap)
            }
        }
    }
}

@Composable
private fun key(id: String, content: @Composable () -> Unit) = androidx.compose.runtime.key(id) { content() }

@Composable
private fun WidgetBox(
    w: DashWidget, edit: Boolean, sample: LiveSample?, cellPx: Float, rowPx: Float,
    onMove: (DashWidget) -> Unit, onTap: (DashWidget) -> Unit
) {
    val density = LocalDensity.current
    var drag by remember(w) { mutableStateOf(Offset.Zero) }
    var resize by remember(w) { mutableStateOf(Offset.Zero) }
    val current by rememberUpdatedState(w)
    val widthPx = (w.w * cellPx + resize.x).coerceAtLeast(cellPx)
    val heightPx = (w.h * rowPx + resize.y).coerceAtLeast(rowPx)
    val meta = remember(w.source) { LiveSources.meta(w.source, App.instance.ddt) }

    var mod = Modifier
        .offset { IntOffset((w.x * cellPx + drag.x).roundToInt(), (w.y * rowPx + drag.y).roundToInt()) }
        .size(with(density) { widthPx.toDp() }, with(density) { heightPx.toDp() })
        .padding(4.dp)
    if (edit) {
        mod = mod
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
            .pointerInput(w.id, edit) { detectTapGestures(onTap = { onTap(current) }) }
            .pointerInput(w.id, edit) {
                detectDragGestures(
                    onDragEnd = {
                        val c = current
                        val nx = ((c.x * cellPx + drag.x) / cellPx).roundToInt().coerceIn(0, COLS - c.w.coerceAtMost(COLS))
                        val ny = ((c.y * rowPx + drag.y) / rowPx).roundToInt().coerceAtLeast(0)
                        drag = Offset.Zero
                        if (nx != c.x || ny != c.y) onMove(c.copy(x = nx, y = ny))
                    },
                    onDragCancel = { drag = Offset.Zero }
                ) { change, amount -> change.consume(); drag += amount }
            }
    }
    Box(mod) {
        WidgetContent(w, meta, sample)
        if (edit) Box(
            Modifier.align(Alignment.BottomEnd).size(28.dp)
                .background(MaterialTheme.colorScheme.primary, CircleShape)
                .pointerInput(w.id) {
                    detectDragGestures(
                        onDragEnd = {
                            val c = current
                            val nw = ((c.w * cellPx + resize.x) / cellPx).roundToInt().coerceIn(1, COLS - c.x)
                            val nh = ((c.h * rowPx + resize.y) / rowPx).roundToInt().coerceIn(1, 16)
                            resize = Offset.Zero
                            if (nw != c.w || nh != c.h) onMove(c.copy(w = nw, h = nh))
                        },
                        onDragCancel = { resize = Offset.Zero }
                    ) { change, amount -> change.consume(); resize += amount }
                },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Filled.OpenInFull, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary) }
    }
}

@Composable
private fun WidgetContent(w: DashWidget, meta: SourceMeta?, sample: LiveSample?) {
    val title = w.title.ifBlank { meta?.name ?: w.source }
    val unit = meta?.unit ?: ""
    val decimals = w.decimals ?: meta?.decimals ?: 0
    val min = w.min ?: meta?.min ?: 0.0
    val max = w.max ?: meta?.max ?: 100.0
    val value = sample?.value
    val warn = w.warnAbove != null && value != null && value > w.warnAbove
    val base = if (w.color == 0L) MaterialTheme.colorScheme.primary else Color(w.color)
    val color = if (warn) Color(0xFFE53935) else base
    val ddtText = sample?.text
    val text = if (LiveSources.isDdt(w.source) && ddtText != null) ddtText else formatValue(value, decimals)
    val frac = if (value == null || max <= min) 0f else ((value - min) / (max - min)).toFloat().coerceIn(0f, 1f)

    androidx.compose.material3.Card(
        Modifier.fillMaxSize(),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        when (w.style) {
            WidgetStyle.GAUGE -> Column(Modifier.fillMaxSize().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                    Canvas(Modifier.fillMaxSize().padding(4.dp)) {
                        val stroke = size.minDimension * 0.1f
                        val d = minOf(size.width, size.height * 1.15f) - stroke
                        val tl = Offset((size.width - d) / 2, (size.height - d * 0.87f) / 2)
                        drawArc(track, 150f, 240f, false, tl, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Round))
                        if (value != null) drawArc(color, 150f, 240f * frac, false, tl, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(unit, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
            WidgetStyle.BAR -> Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("$text $unit", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
                Spacer(Modifier.height(6.dp))
                val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                    drawRoundRect(track, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
                    drawRoundRect(color, size = Size(size.width * frac, size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
                }
            }
            WidgetStyle.NUMBER -> Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.Center) {
                Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(text, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(4.dp))
                    Text(unit, style = MaterialTheme.typography.labelMedium)
                }
            }
            WidgetStyle.BIG -> Column(Modifier.fillMaxSize().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Text(text, fontSize = 64.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
                Text("$unit · $title", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            WidgetStyle.CHART -> Column(Modifier.fillMaxSize().padding(10.dp)) {
                Row {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("$text $unit", fontWeight = FontWeight.Bold)
                }
                val values = sample?.history ?: emptyList()
                val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
                Canvas(Modifier.fillMaxSize().padding(top = 6.dp)) {
                    for (i in 0..3) { val y = size.height * i / 3; drawLine(grid, Offset(0f, y), Offset(size.width, y)) }
                    if (values.size < 2) return@Canvas
                    val lo = values.min(); val hi = values.max(); val range = if (hi - lo < 1e-4f) 1f else hi - lo
                    val path = Path()
                    val step = size.width / (values.size - 1)
                    values.forEachIndexed { i, v ->
                        val x = i * step; val y = size.height - (v - lo) / range * size.height
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, color, style = Stroke(width = 4f))
                }
            }
        }
    }
}

@Composable
private fun WidgetConfigDialog(initial: DashWidget, onDismiss: () -> Unit, onSave: (DashWidget) -> Unit, onDelete: () -> Unit) {
    var w by remember { mutableStateOf(initial) }
    var pickSource by remember { mutableStateOf(false) }
    var minS by remember { mutableStateOf(initial.min?.toString() ?: "") }
    var maxS by remember { mutableStateOf(initial.max?.toString() ?: "") }
    var decS by remember { mutableStateOf(initial.decimals?.toString() ?: "") }
    var warnS by remember { mutableStateOf(initial.warnAbove?.toString() ?: "") }
    val meta = remember(w.source) { LiveSources.meta(w.source, App.instance.ddt) }
    val num = KeyboardOptions(keyboardType = KeyboardType.Decimal)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Anzeige einstellen") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Messwert", style = MaterialTheme.typography.labelLarge)
                OutlinedButton(onClick = { pickSource = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(meta?.let { "${it.name} (${it.unit.ifBlank { "–" }})" } ?: w.source, maxLines = 2)
                }
                Text("Darstellung", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (s in WidgetStyle.values()) FilterChip(w.style == s, {
                        w = w.copy(style = s, w = s.defW.coerceAtMost(4 - w.x).coerceAtLeast(1), h = s.defH)
                    }, label = { Text(s.label) })
                }
                Text("Farbe", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (c in widgetPalette) {
                        val col = if (c == 0L) MaterialTheme.colorScheme.primary else Color(c)
                        Box(
                            Modifier.size(34.dp).background(col, CircleShape)
                                .border(if (w.color == c) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                .clickable { w = w.copy(color = c) },
                            contentAlignment = Alignment.Center
                        ) { if (c == 0L) Text("A", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold) }
                    }
                }
                OutlinedTextField(w.title, { w = w.copy(title = it) }, label = { Text("Titel (leer = automatisch)") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(minS, { minS = it }, label = { Text("Min ${meta?.min?.let { "(${it.toInt()})" } ?: ""}") },
                        singleLine = true, keyboardOptions = num, modifier = Modifier.weight(1f))
                    OutlinedTextField(maxS, { maxS = it }, label = { Text("Max ${meta?.max?.let { "(${it.toInt()})" } ?: ""}") },
                        singleLine = true, keyboardOptions = num, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(decS, { decS = it.filter { c -> c.isDigit() }.take(1) }, label = { Text("Nachkommast.") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(warnS, { warnS = it }, label = { Text("Warnung ab") },
                        singleLine = true, keyboardOptions = num, modifier = Modifier.weight(1f))
                }
                Text("Größe: ${w.w} × ${w.h} (Breite × Höhe im Raster)", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = onDelete) { Text("Anzeige entfernen", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                fun d(s: String) = s.replace(',', '.').toDoubleOrNull()
                onSave(w.copy(min = d(minS), max = d(maxS), decimals = decS.toIntOrNull(), warnAbove = d(warnS)))
            }) { Text("Übernehmen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )

    if (pickSource) SourcePicker(onDismiss = { pickSource = false }) { key ->
        w = w.copy(source = key); pickSource = false
    }
}

@Composable
fun SourcePicker(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val app = App.instance
    val supported by app.session.supported.collectAsState()
    val files by app.ddt.files.collectAsState()
    var q by remember { mutableStateOf("") }
    val std = remember(supported) {
        listOf(Pids.battery) + Pids.standard.filter { supported.isEmpty() || it.pid in supported }
    }
    val ddtItems = remember(q, files) {
        if (q.length < 2) emptyList() else files.flatMap { f ->
            val ecu = app.ddt.load(f.id) ?: return@flatMap emptyList()
            ecu.readRequests.flatMap { r ->
                r.received.filter { it.name.contains(q, true) || r.name.contains(q, true) }
                    .map { Triple(LiveSources.ddtKey(f.id, r.name, it.name), it.name, ecu.ecuName) }
            }
        }.take(200)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Messwert wählen") },
        text = {
            Column {
                OutlinedTextField(q, { q = it }, label = { Text("Suchen") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 440.dp)) {
                    item { Text("OBD-Standard", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp)) }
                    items(std.filter { q.isBlank() || it.name.contains(q, true) }) { d ->
                        Text("${d.name} (${d.unit.ifBlank { "–" }})", Modifier.fillMaxWidth().clickable { onPick(d.key) }.padding(vertical = 10.dp))
                        HorizontalDivider()
                    }
                    if (files.isNotEmpty()) {
                        item {
                            Text(
                                if (q.length < 2) "Renault-Steuergeräte: Suchbegriff eingeben (z. B. „Temp“, „Druck“, „Batterie“)"
                                else "Renault-Steuergeräte (${ddtItems.size})",
                                style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp)
                            )
                        }
                        items(ddtItems) { (key, name, ecuName) ->
                            Column(Modifier.fillMaxWidth().clickable { onPick(key) }.padding(vertical = 8.dp)) {
                                Text(name)
                                Text(ecuName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Schließen") } }
    )
}
