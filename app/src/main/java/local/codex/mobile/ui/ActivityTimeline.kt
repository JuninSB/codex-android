package local.codex.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import local.codex.mobile.R
import local.codex.mobile.core.string
import org.json.JSONObject

internal fun JSONObject.executing() = string("status") in setOf("inProgress", "in_progress", "running")
private fun JSONObject.failed() = string("status") in setOf("failed", "declined", "interrupted") ||
    (string("exit")?.toIntOrNull() ?: 0) != 0

@Composable internal fun ActivityGroup(entries: List<JSONObject>, running: Boolean, stop: (String, String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val active = if (running) entries.count { it.executing() } else 0
    val failures = entries.count { it.failed() }
    val label = when {
        active > 0 -> "$active em execução"
        entries.size == 1 -> entries.first().string("environment") ?: "Terminal"
        else -> "${entries.size} atividades"
    }
    val sample = entries.lastOrNull { it.failed() } ?: entries.lastOrNull { it.executing() } ?: entries.last()
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { open = true }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (active > 0) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Ink.Link)
        else Symbol(R.drawable.symbol_terminal, null, Modifier.size(19.dp), Ink.Muted)
        Column(Modifier.weight(1f)) {
            Text(if (failures == 0) label else "$label · $failures com erro",
                color = if (failures == 0) Ink.Muted else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelLarge)
            Text(sample.optString("text").lineSequence().first().take(150), maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = mono, color = Ink.Muted)
        }
        Symbol(R.drawable.symbol_chevron_right, "Inspecionar atividades", Modifier.size(18.dp), Ink.Muted)
    }
    if (open) ActivitySheet(entries, stop) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ActivitySheet(entries: List<JSONObject>, stop: (String, String?) -> Unit, close: () -> Unit) {
    var filter by remember { mutableStateOf("") }
    val visible = remember(entries, filter) {
        entries.asReversed().filter { item -> filter.isBlank() ||
            listOf("environment","text","output").any { item.optString(it).contains(filter, true) } }
    }
    ModalBottomSheet(onDismissRequest = close, containerColor = Ink.Surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.88f).imePadding().padding(horizontal = 16.dp)) {
            Text("Atividades", style = MaterialTheme.typography.titleLarge)
            if (entries.size > 1) OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp),
                leadingIcon = { Symbol(R.drawable.symbol_search, null, color = Ink.Muted) },
                placeholder = { Text("Ferramenta, comando ou saída") }, singleLine = true)
            if (visible.isEmpty()) Text("Nenhuma atividade encontrada.", color = Ink.Muted)
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(visible, key = { it.getString("id") }) {
                    CommandExecution(it, stop = stop, initiallyOpen = entries.size == 1)
                    HorizontalDivider(color = Ink.Divider)
                }
            }
        }
    }
}
