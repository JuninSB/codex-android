package local.codex.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import local.codex.mobile.R
import local.codex.mobile.core.MobileState
import local.codex.mobile.core.MobileViewModel
import local.codex.mobile.core.objects
import local.codex.mobile.core.string
import org.json.JSONArray
import org.json.JSONObject

private fun JSONArray?.names(): List<String> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun IntegrationsSheet(state: MobileState, vm: MobileViewModel, dismiss: () -> Unit) {
    val chat = state.active
    var page by rememberSaveable { mutableIntStateOf(0) }
    var revision by remember { mutableIntStateOf(0) }
    var data by remember(chat) { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(false) }
    var busy by remember(chat) { mutableStateOf<String?>(null) }
    var error by remember(chat) { mutableStateOf<String?>(null) }
    var search by rememberSaveable(page) { mutableStateOf("") }
    val contextMode = remember(state.busy, state.connected) { vm.contextModeEnabled }
    val scope = rememberCoroutineScope()
    LaunchedEffect(chat, state.connected, revision) {
        if (!state.connected) {
            data = null
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        try {
            data = vm.integrations(chat)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Falha ao ler as integrações."
        } finally {
            loading = false
        }
    }
    val servers = remember(data) { data?.optJSONArray("servers").objects() }
    val skills = remember(data, search) {
        data?.optJSONArray("skills").objects().filter {
            search.isBlank() || it.optString("name").contains(search, true) ||
                it.optString("description").contains(search, true)
        }
    }
    ModalBottomSheet(onDismissRequest = dismiss, containerColor = Ink.Surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.87f).imePadding()) {
            Row(Modifier.padding(start = 20.dp, end = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Integrações", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(enabled = state.connected && !loading && busy == null, onClick = { revision++ }) {
                    Symbol(R.drawable.symbol_refresh, "Atualizar integrações")
                }
            }
            TabRow(selectedTabIndex = page, containerColor = Ink.Surface, contentColor = Ink.Text) {
                listOf("MCP", "Skills").forEachIndexed { index, label ->
                    Tab(selected = page == index, onClick = { page = index }, text = { Text(label) })
                }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!state.connected && state.startup != null) StartupShell(state.startup)
            if (page == 1) PanelSearch(search, "Filtrar skills") { search = it }
            key(page) {
                LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 20.dp)) {
                    if (page == 0) {
                        item {
                            ListItem(
                                headlineContent = { Text("Context Mode") },
                                supportingContent = { Text("Ativa MCP, hooks e skills para recuperar contexto após compactações. Reinicia o serviço no Ubuntu.") },
                                trailingContent = {
                                    Switch(checked = contextMode, onCheckedChange = vm::setContextMode,
                                        enabled = state.connected && !state.busy && busy == null &&
                                            state.queue.isEmpty() && state.chats.none { it.optBoolean("running") })
                                }, colors = ListItemDefaults.colors(containerColor = Ink.Surface)
                            )
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Ink.Divider)
                            SectionLabel("Servidores")
                        }
                    }
                    if (!state.connected) item { IntegrationNote("Aguardando conexão com o Ubuntu…") }
                    error?.let { message -> item { IntegrationNote(message, true) } }
                    data?.optJSONArray("errors").names().forEach { message ->
                        item { IntegrationNote(message, true) }
                    }
                    if (page == 0) {
                        if (servers.isEmpty() && data != null && !loading) item { IntegrationNote("Nenhum servidor listado.") }
                        items(servers) { server ->
                            key(server.optString("name")) { ServerRow(server) }
                        }
                    } else {
                        if (skills.isEmpty() && data != null && !loading) item { IntegrationNote("Nenhuma skill encontrada.") }
                        items(skills) { skill ->
                            val path = skill.string("path")
                            val enabled = skill.optBoolean("enabled")
                            ListItem(
                                headlineContent = { Text(skill.optString("name")) },
                                supportingContent = {
                                    Column {
                                        skill.string("description")?.let { Text(it) }
                                        if (path != null) Text(path, color = Ink.Link, style = mono)
                                    }
                                },
                                trailingContent = {
                                    if (busy != null && busy == path) CircularProgressIndicator(Modifier.size(22.dp))
                                    else if (path != null && skill.has("enabled")) Switch(checked = enabled,
                                        enabled = !state.busy && !loading && state.connected && busy == null && !state.running,
                                        onCheckedChange = { next ->
                                            busy = path
                                            scope.launch {
                                                try {
                                                    vm.toggleSkill(chat, path, next)
                                                    revision++
                                                } catch (e: CancellationException) {
                                                    throw e
                                                } catch (e: Exception) {
                                                    error = e.message ?: "Falha ao alterar a skill."
                                                } finally {
                                                    busy = null
                                                }
                                            }
                                        })
                                }, colors = ListItemDefaults.colors(containerColor = Ink.Surface)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun IntegrationNote(message: String, failed: Boolean = false) {
    Text(message, Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
        style = MaterialTheme.typography.bodyMedium, color = if (failed) MaterialTheme.colorScheme.error else Ink.Muted)
}

@Composable private fun ServerRow(server: JSONObject) {
    val tools = remember(server) { server.optJSONArray("tools").names().sorted() }
    var open by rememberSaveable { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable(enabled = tools.isNotEmpty()) { open = !open },
        headlineContent = { Text(server.optString("name")) },
        supportingContent = {
            val status = when (val auth = server.string("authStatus")) {
                "notLoggedIn" -> "Sem login"
                "bearerToken" -> "Token"
                "oAuth", "oauth" -> "OAuth"
                "unsupported", "unknown" -> null
                else -> auth
            }
            val runtime = when (server.string("runtimeStatus")) {
                "notStarted" -> "Não iniciado"
                "starting" -> "Iniciando"
                "connected" -> "Conectado"
                "authenticationRequired" -> "Login necessário"
                "failed" -> "Falha na conexão"
                "cancelled" -> "Cancelado"
                "disabled" -> "Desativado"
                else -> null
            }
            val count = if (tools.size == 1) "1 ferramenta" else "${tools.size} ferramentas"
            Text(listOfNotNull(runtime, count, status).joinToString(" · "))
        },
        leadingContent = { Symbol(R.drawable.symbol_terminal, null, color = Ink.Link) },
        trailingContent = {
            if (tools.isNotEmpty()) Symbol(if (open) R.drawable.symbol_expand_more else R.drawable.symbol_chevron_right,
                if (open) "Ocultar ferramentas" else "Mostrar ferramentas", color = Ink.Muted)
        },
        colors = ListItemDefaults.colors(containerColor = Ink.Surface)
    )
    server.string("toolsError")?.let { IntegrationNote(it, true) }
    if (open) tools.forEach { Text(it, Modifier.padding(start = 56.dp, end = 16.dp, bottom = 8.dp), style = mono) }
}
