package local.codex.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import local.codex.mobile.core.MobileState
import local.codex.mobile.core.MobileViewModel
import local.codex.mobile.core.RateWindow
import local.codex.mobile.core.includedRateMeters
import local.codex.mobile.core.contextRemaining
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun UsageSheet(state: MobileState, vm: MobileViewModel, dismiss: () -> Unit) {
    val snapshot = state.rateLimits?.let { limits ->
        limits.optJSONObject("rateLimitsByLimitId")?.optJSONObject("codex")
            ?: limits.optJSONObject("rateLimits")
    }
    val reported = listOfNotNull(snapshot?.optJSONObject("primary"), snapshot?.optJSONObject("secondary"))
    val windows = reported
        .map { RateWindow(it.optInt("windowDurationMins"), it.optDouble("usedPercent")) }
    val context = state.chat?.optJSONObject("usage")
    val contextWindow = context?.optLong("modelContextWindow", -1) ?: -1
    val contextUsed = context?.optJSONObject("last")?.optLong("totalTokens", -1) ?: -1
    val rows = buildList {
        addAll(includedRateMeters(windows))
        if (contextWindow > 0 && contextUsed >= 0) add("Contexto" to contextRemaining(contextWindow, contextUsed))
    }

    ModalBottomSheet(onDismissRequest = dismiss, containerColor = Ink.Surface) {
        var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
        LaunchedEffect(Unit) {
            while (true) {
                now = System.currentTimeMillis() / 1000
                kotlinx.coroutines.delay(1000)
            }
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp)
        ) {
            Text("Uso restante", style = MaterialTheme.typography.titleLarge)
            rows.forEach { (label, remaining) ->
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f))
                        Text("${remaining.roundToInt()}%", color = Ink.Muted)
                    }
                    LinearProgressIndicator(
                        progress = { (remaining / 100).toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                        color = Ink.Accent,
                        trackColor = Ink.Divider,
                        gapSize = 0.dp,
                        drawStopIndicator = {}
                    )
                    val windowMinutes = when (label) { "5 h" -> 300; "Semanal" -> 10_080; else -> 0 }
                    val reset = reported.firstOrNull { it.optInt("windowDurationMins") == windowMinutes }
                        ?.optLong("resetsAt", 0) ?: 0
                    if (windowMinutes > 0 && reset > 0) {
                        val seconds = (reset - now).coerceAtLeast(0)
                        val parts = listOf(seconds / 86400 to "d", seconds / 3600 % 24 to "h",
                            seconds / 60 % 60 to "min", seconds % 60 to "s")
                        val remainingTime = parts.dropWhile { it.first == 0L }.take(2)
                            .joinToString(" ") { "${it.first} ${it.second}" }.ifBlank { "0 s" }
                        Text("Renova em $remainingTime", color = Ink.Muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (contextWindow > 0 && contextUsed >= 0) {
                Text("%,d de %,d tokens usados · percentual com reserva de 12 mil".format(contextUsed, contextWindow), color = Ink.Muted,
                    style = MaterialTheme.typography.bodyMedium)
            }
            state.chat?.takeIf { it.has("compactions") }?.let {
                Text("Compactações registradas · ${it.optInt("compactions")}", color = Ink.Muted,
                    style = MaterialTheme.typography.bodyMedium)
            }
            val chatId = state.active
            if (chatId != null && state.connected && remember(state.connected) { vm.contextModeEnabled }) {
                var show by remember(chatId) { mutableStateOf(false) }
                TextButton(onClick = { show = !show }) {
                    Text(if (show) "Ocultar relatório" else "Ver economia do Context Mode", color = Ink.Link)
                }
                if (show) {
                    val report by produceState<String?>(null, chatId) {
                        value = try { vm.contextStats(chatId) }
                        catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { e.message ?: "Relatório indisponível." }
                    }
                    report?.let { Text(it, style = mono) } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            if (state.rateLimitsLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (rows.isEmpty()) Text("Sem dados de uso disponíveis.", color = Ink.Muted)
        }
    }
}
