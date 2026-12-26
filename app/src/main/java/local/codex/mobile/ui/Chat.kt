package local.codex.mobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.horizontalScroll
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import local.codex.mobile.R
import local.codex.mobile.core.MobileState
import local.codex.mobile.core.MobileViewModel
import local.codex.mobile.core.objects
import local.codex.mobile.core.string
import org.json.JSONObject

internal fun projectName(path: String?): String {
    if (path == null) return "Projetos"
    val name = path.trimEnd('/').substringAfterLast('/')
    return if (name.matches(Regex("[a-f0-9-]{36}"))) "Arquivos do chat" else name.ifBlank { "/" }
}
internal fun effortName(name: String?) = when (name) {
    "none" -> "Nenhum"
    "minimal" -> "Mínimo"
    "low" -> "Baixo"
    "medium" -> "Médio"
    "high" -> "Alto"
    "xhigh" -> "Muito alto"
    "max" -> "Máximo"
    "ultra" -> "Ultra"
    else -> name ?: "Esforço"
}

private sealed interface ChatRow {
    val key: String
    data class Message(val value: JSONObject) : ChatRow { override val key = value.optString("id") }
    data class Activities(val entries: List<JSONObject>) : ChatRow { override val key = "device-" + entries.first().optString("id") }
}

private fun groupActivities(messages: List<JSONObject>): List<ChatRow> {
    val result = mutableListOf<ChatRow>()
    val group = mutableListOf<JSONObject>()
    fun flush() { if (group.isNotEmpty()) { result.add(ChatRow.Activities(group.toList())); group.clear() } }
    for (entry in messages) {
        if (entry.optString("type") == "command") group.add(entry)
        else { flush(); result.add(ChatRow.Message(entry)) }
    }
    flush()
    return result
}

@Composable internal fun ChatScreen(
    state: MobileState,
    vm: MobileViewModel,
    compact: Boolean,
    openDrawer: () -> Unit,
    openFolders: () -> Unit,
    chooseProject: () -> Unit,
    openUsage: () -> Unit,
    openCredentials: () -> Unit,
    configure: () -> Unit,
    reconnect: () -> Unit,
    openAttachments: () -> Unit,
    resumeLastChat: () -> Unit,
    messageTarget: Int?,
    onMessageOpened: () -> Unit
) {
    val chat = state.chat
    var panel by remember(state.active) { mutableStateOf<String?>(null) }
    val browserCall = state.approvals.firstOrNull { it.optJSONObject("params")?.string("target") == "Prévia local" }
    val title = chat?.string("title") ?: "Nova conversa"
    val model = chat?.string("model") ?: if (state.active == null) state.preferredModel else null
    val displayModel = state.catalog.firstOrNull { it.string("model") == model }?.string("displayName") ?: model
    val messages = remember(chat) { chat?.optJSONArray("messages").objects() }
    val rows = remember(messages) { groupActivities(messages) }
    val commands = remember(messages) { messages.filter { it.string("type") == "command" } }
    when (panel) {
        "tools" -> IntegrationsSheet(state, vm) { panel = null }
        "activities" -> ActivitySheet(commands, vm::stopTool) { panel = null }
        "browser" -> state.active?.let { id ->
            val address = runCatching { JSONObject(browserCall?.getJSONObject("params")?.getString("command") ?: "{}").string("url") }.getOrNull()
            ProjectPreview(id, vm, address) { panel = null }
        }
    }
    val scope = rememberCoroutineScope()
    val pending = state.queue.filter { entry ->
        entry.chat == state.active && messages.none { it.optString("id") == entry.id && entry.error == null }
    }
    val list = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    fun dismissInput() {
        focus.clearFocus(force = true)
        keyboard?.hide()
    }
    val ready = state.connected && state.accountLoaded && state.account != null
    val loading = state.running || state.busy
    val lastMessage = messages.lastOrNull()
    val activeCommand = if (state.running) commands.lastOrNull {
        it.string("environment") !in setOf("Controle do dispositivo", "ADB shell") && it.executing()
    } else null
    var pinned by remember(state.active) { mutableStateOf(true) }
    var highlighted by remember(state.active) { mutableStateOf<String?>(null) }
    LaunchedEffect(messageTarget) {
        val target = messageTarget ?: return@LaunchedEffect
        val result = messages.withIndex().filter { it.value.string("type") == "user" }.getOrNull(target - 1)
        if (result == null) {
            vm.report("Mensagem $target não encontrada neste chat.")
        } else {
            pinned = false
            val rowIndex = rows.indexOfFirst { row ->
                row is ChatRow.Message && row.value.optString("id") == result.value.optString("id")
            }
            if (rowIndex >= 0) list.scrollToItem(rowIndex)
            highlighted = result.value.string("id")
        }
        onMessageOpened()
    }
    LaunchedEffect(highlighted) {
        if (highlighted != null) {
            kotlinx.coroutines.delay(1800)
            highlighted = null
        }
    }
    LaunchedEffect(state.active) { dismissInput() }
    LaunchedEffect(list, state.active) {
        snapshotFlow { list.isScrollInProgress to list.canScrollForward }.collect { (scrolling, canScroll) ->
            if (scrolling) pinned = !canScroll
        }
    }
    LaunchedEffect(state.active, rows.size, pending.size, lastMessage) {
        if (pinned && rows.size + pending.size > 0) list.scrollToItem(rows.size + pending.size - 1, 1000000)
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (compact) ControlButton(R.drawable.symbol_menu, "Conversas") { dismissInput(); openDrawer() }
                Column(Modifier.weight(1f).clickable(enabled = ready && !loading) { dismissInput(); configure() }
                    .heightIn(min = 48.dp), verticalArrangement = Arrangement.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(displayModel ?: "Codex", Modifier.weight(1f, fill = false), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Symbol(R.drawable.symbol_expand_more, "Modelo e esforço", Modifier.size(18.dp), Ink.Muted)
                    }
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ink.Muted,
                        style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { dismissInput(); openFolders() }) {
                    Symbol(R.drawable.symbol_folder, "Abrir " + projectName(chat?.string("cwd")))
                }
                var menuOpen by remember { mutableStateOf(false) }
                Box {
                    ControlButton(R.drawable.symbol_ellipsis, "Opções") {
                        dismissInput()
                        menuOpen = true
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false },
                        modifier = Modifier.border(1.dp, Ink.Contour, RoundedCornerShape(14.dp))) {
                        DropdownMenuItem(text = { Text("Atividades e terminal") }, enabled = commands.isNotEmpty(),
                            leadingIcon = { Symbol(R.drawable.symbol_terminal, null) },
                            onClick = { menuOpen = false; panel = "activities" })
                        DropdownMenuItem(text = { Text("Prévia local") }, enabled = state.active != null,
                            leadingIcon = { Symbol(R.drawable.symbol_code, null) },
                            onClick = { menuOpen = false; panel = "browser" })
                        DropdownMenuItem(text = { Text("MCP e skills") },
                            leadingIcon = { Symbol(R.drawable.symbol_tune, null) },
                            onClick = { menuOpen = false; panel = "tools" })
                        HorizontalDivider(color = Ink.Divider)
                        DropdownMenuItem(text = { Text("Abrir pasta atual") },
                            leadingIcon = { Symbol(R.drawable.symbol_folder_open, null) },
                            onClick = { menuOpen = false; openFolders() })
                        DropdownMenuItem(text = { Text("Trocar pasta do projeto") }, enabled = ready && !state.running,
                            leadingIcon = { Symbol(R.drawable.symbol_folder, null) },
                            onClick = { menuOpen = false; chooseProject() })
                        DropdownMenuItem(text = { Text("Uso") }, leadingIcon = { Symbol(R.drawable.symbol_bar_chart, null) },
                            onClick = { menuOpen = false; openUsage() })
                        DropdownMenuItem(text = { Text("Credenciais") }, leadingIcon = { Symbol(R.drawable.symbol_account_circle, null) },
                            onClick = { menuOpen = false; openCredentials() })
                        DropdownMenuItem(
                            text = { Column {
                                Text("Modo YOLO")
                                Text("Executa comandos no Ubuntu, ADB e Termux sem confirmação", color = Ink.Muted,
                                    style = MaterialTheme.typography.bodySmall)
                            } },
                            trailingIcon = { Switch(checked = state.yolo, onCheckedChange = null) },
                            onClick = { vm.setYolo(!state.yolo); menuOpen = false }
                        )
                    }
                }
            }
            val progressAlpha by animateFloatAsState(if (loading) 1f else 0f, tween(180), label = "chat progress")
            Box(Modifier.fillMaxWidth().height(2.dp)) {
                if (loading || progressAlpha > 0f) {
                    LinearProgressIndicator(Modifier.fillMaxSize().alpha(progressAlpha), color = Ink.Accent,
                        trackColor = Ink.Surface)
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (messages.isNotEmpty() || pending.isNotEmpty()) LazyColumn(
                Modifier.widthIn(max = 800.dp).fillMaxWidth().fillMaxHeight(),
                state = list,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(rows, key = { it.key }, contentType = { if (it is ChatRow.Message) it.value.string("type") else "activity" }) { row ->
                    when (row) {
                        is ChatRow.Message -> {
                            val highlight by animateColorAsState(
                                if (highlighted == row.value.string("id")) Ink.Accent.copy(alpha = .16f)
                                else androidx.compose.ui.graphics.Color.Transparent, label = "Mensagem referenciada")
                            Box(Modifier.fillMaxWidth().background(highlight, RoundedCornerShape(18.dp))) { Message(row.value, vm::stopTool, vm::prompt) }
                        }
                        is ChatRow.Activities -> if (row.entries.all { it.string("environment") == "Controle do dispositivo" })
                            DeviceActionGroup(row.entries, state.running && row.entries.any { it.executing() }, vm::stopTool)
                        else ActivityGroup(row.entries, state.running, vm::stopTool)
                    }
                }
                items(pending, key = { "queued-" + it.id }) { entry ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f, fill = false)) {
                            val message = JSONObject().put("id", entry.id).put("type", "user").put("text", entry.text)
                                .put("files", org.json.JSONArray(entry.attachments.objects().map { it.optString("name") }))
                            Message(message)
                            Text(entry.error ?: if (state.sending == entry.id) "Enviando…" else "Na fila",
                                color = if (entry.error != null) MaterialTheme.colorScheme.error else Ink.Muted,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { vm.removeQueued(entry.id) }, enabled = state.sending != entry.id) {
                            Symbol(R.drawable.symbol_close, "Remover mensagem da fila")
                        }
                    }
                }
            } else if (state.syncingChat && state.active != null) {
                Column(Modifier.align(Alignment.TopCenter).widthIn(max = 800.dp).fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.align(Alignment.End).fillMaxWidth(.62f).height(54.dp)
                        .background(Ink.Surface, RoundedCornerShape(16.dp)))
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        repeat(3) { line ->
                            Box(Modifier.fillMaxWidth(if (line == 2) .58f else .87f).height(9.dp)
                                .background(Ink.Surface, RoundedCornerShape(6.dp)))
                        }
                    }
                }
            } else {
                Column(
                    Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_codex_official),
                        contentDescription = null, modifier = Modifier.size(52.dp))
                    Text("O que vamos construir?", textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.headlineMedium)
                    Text(projectName(chat?.string("cwd")), Modifier.clickable { openFolders() }.padding(8.dp),
                        color = Ink.Muted, style = MaterialTheme.typography.bodyLarge)
                    if (state.chats.any { !it.optBoolean("archived") }) {
                        TextButton(onClick = resumeLastChat) { Text("Retomar último chat", color = Ink.Link) }
                    }
                }
            }
            if (!pinned && rows.isNotEmpty()) FilledTonalIconButton(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                onClick = { scope.launch { list.scrollToItem(rows.size + pending.size - 1, 1000000); pinned = true } }
            ) { Symbol(R.drawable.symbol_arrow_upward, "Ir ao fim", Modifier.rotate(180f)) }
        }
        Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 800.dp).fillMaxWidth().padding(horizontal = 12.dp)) {
            state.connectionError?.let { error ->
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(error, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { dismissInput(); reconnect() }) { Text("Reconectar") }
                }
            }
            if (state.connected && !state.networkAvailable) {
                Text("Sem internet. As mensagens aguardam na fila.",
                    Modifier.padding(start = 10.dp, bottom = 6.dp), color = Ink.Muted,
                    style = MaterialTheme.typography.bodyMedium)
            }
            if (state.deviceControlChat == state.active && state.active != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Controle do dispositivo ativo", Modifier.weight(1f), color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = vm::stopDeviceControl) { Text("Encerrar") }
                }
            }
            if (ready) for (request in state.approvals.filterNot { it.optBoolean("credential") && state.credentialSessionChat == state.active }) {
                if (request === browserCall) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Testar projeto local?", Modifier.weight(1f))
                        TextButton({ vm.approve(request.getString("id"), false) }) { Text("Recusar") }
                        TextButton({ panel = "browser" }) { Text("Abrir") }
                    }
                } else Approval(request, vm)
            }
            AnimatedVisibility(state.running && activeCommand == null) {
                Text("Codex trabalhando…", Modifier.padding(start = 10.dp, bottom = 6.dp),
                    color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
            }
            if (activeCommand != null) {
                MiniShell(activeCommand, vm::stopTool)
            }
            CredentialSuggestions(state, vm::prompt)
            Composer(state, vm, ready, { dismissInput(); openAttachments() }) {
                dismissInput()
                pinned = true
                vm.send()
            }
        }
    }
}

@Composable private fun Composer(
    state: MobileState,
    vm: MobileViewModel,
    ready: Boolean,
    chooseFiles: () -> Unit,
    submit: () -> Unit
) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 10.dp),
        color = Ink.Surface, shape = RoundedCornerShape(28.dp),
        border = BorderStroke(1.dp, Ink.Contour)
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
            if (state.attachments.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState())) {
                for (attachment in state.attachments) Row(Modifier.widthIn(max = 230.dp).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Symbol(R.drawable.symbol_attach_file, null, color = Ink.Muted)
                    Text(attachment.name, Modifier.weight(1f, fill = false).padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { vm.remove(attachment) }) { Symbol(R.drawable.symbol_close, "Remover anexo") }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                IconButton(onClick = chooseFiles, enabled = ready && !state.busy, modifier = Modifier.size(42.dp)) {
                    Symbol(R.drawable.symbol_add, "Anexar arquivos")
                }
                ComposerInput(state.prompt, vm::prompt, Modifier.weight(1f))
                val hasDraft = state.prompt.isNotBlank() || state.attachments.isNotEmpty()
                val stop = state.running && !hasDraft
                val enabled = hasDraft || (ready && stop && !state.busy)
                val fill by animateColorAsState(if (enabled) Ink.Accent else Ink.Elevated, label = "send")
                FilledIconButton(
                    onClick = submit,
                    enabled = enabled, modifier = Modifier.size(42.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = fill, disabledContainerColor = fill)
                ) {
                    Symbol(if (stop) R.drawable.symbol_stop else R.drawable.symbol_arrow_upward,
                        if (stop) "Interromper resposta" else "Enviar mensagem",
                        color = if (enabled) Ink.Text else Ink.Muted)
                }
            }
        }
    }
}

@Composable private fun ComposerInput(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val requester = remember { FocusRequester() }
    var editing by remember { mutableStateOf(false) }
    var acquired by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val field = modifier.heightIn(min = 42.dp, max = 132.dp)
    val placeholder = "Mensagem…"
    if (editing) {
        BasicTextField(
            value, onChange,
            field.focusRequester(requester).onFocusChanged { focus ->
                if (focus.isFocused) acquired = true
                else if (acquired) {
                    acquired = false
                    editing = false
                }
            }.padding(horizontal = 6.dp, vertical = 10.dp),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink.Text),
            cursorBrush = SolidColor(Ink.Link),
            maxLines = 5,
            decorationBox = { input -> Box {
                if (value.isEmpty()) Text(placeholder, color = Ink.Muted)
                input()
            } }
        )
        LaunchedEffect(Unit) {
            requester.requestFocus()
            keyboard?.show()
        }
    } else {
        Text(value.ifEmpty { placeholder },
            field.clickable(onClickLabel = "Editar mensagem") { editing = true }
                .padding(horizontal = 6.dp, vertical = 10.dp),
            color = if (value.isEmpty()) Ink.Muted else Ink.Text, style = MaterialTheme.typography.bodyLarge,
            maxLines = 5, overflow = TextOverflow.Ellipsis)
    }
}

@Composable private fun Message(message: JSONObject, stop: ((String, String?) -> Unit)? = null, edit: ((String) -> Unit)? = null) {
    val text = message.string("text").orEmpty()
    when (message.string("type")) {
        "user" -> UserMessage(message, text, edit)
        "agent" -> if (text.isNotEmpty()) MessageActions(text, outgoing = false) {
            MarkdownBody(text, selectable = false)
        }
        "command" -> CommandExecution(message, stop = stop)
        "diff" -> if (text.isNotBlank()) DiffDetails("Alterações do turno", message, text)
        "worked" -> WorkedFooter(message)
        "compaction" -> {
            val status = message.string("status")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (status == "running") CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                else Symbol(R.drawable.symbol_description, null, Modifier.size(16.dp), Ink.Muted)
                Text(when (status) {
                    "running" -> "Compactando contexto…"
                    "completed" -> "Contexto compactado"
                    else -> "Compactação interrompida"
                }, color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        "change" -> {
            val changes = message.optJSONArray("changes").objects()
            val artifacts = LocalArtifactAccess.current
            val uri = LocalUriHandler.current
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(when(message.string("status")) {
                    "failed" -> "Falha na edição"
                    "inProgress" -> "Editando arquivos…"
                    "declined" -> "Alteração recusada"
                    else -> "Arquivos alterados"
                }, color = Ink.Muted, style = MaterialTheme.typography.labelMedium)
                if (changes.isNotEmpty()) changes.forEach { change ->
                    val file = change.string("path").orEmpty()
                    val target = artifacts?.resolve(file)
                    DiffDetails(file, change, change.string("diff").orEmpty(),
                        if (target == null) null else ({ uri.openUri(artifactLink(target)) }))
                } else text.lineSequence().filter(String::isNotBlank).forEach { file ->
                    val target = artifacts?.resolve(file)
                    Text(file, if (target == null) Modifier else Modifier.clickable { uri.openUri(artifactLink(target)) },
                        color = if (target == null) Ink.Muted else Ink.Link, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        "notice" -> Text(text, color = MaterialTheme.colorScheme.error)
    }
}

@Composable private fun DiffDetails(label: String, change: JSONObject, diff: String, openFile: (() -> Unit)? = null) {
    var expanded by rememberSaveable(label) { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp)
            .clickable(enabled = diff.isNotBlank() || openFile != null) {
                if (diff.isNotBlank()) expanded = !expanded else openFile?.invoke()
            }.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Symbol(R.drawable.symbol_description, null, Modifier.size(17.dp), Ink.Muted)
            Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium)
            if (change.has("added")) {
                Text("+${change.optInt("added")}", color = androidx.compose.ui.graphics.Color(0xFF66D68A), style = mono)
                Text("−${change.optInt("removed")}", color = androidx.compose.ui.graphics.Color(0xFFFF8383), style = mono)
            }
            if (diff.isNotBlank()) Symbol(R.drawable.symbol_expand_more, null,
                Modifier.size(18.dp).rotate(if (expanded) 180f else 0f), Ink.Muted)
        }
        if (change.optBoolean("truncated")) Text("Diff parcial", color = Ink.Muted)
        if (expanded) {
            CodePanel("diff", diff)

            if (openFile != null) TextButton(onClick = openFile) { Text("Abrir arquivo") }
        }
    }
}

@Composable private fun WorkedFooter(message: JSONObject) {
    val context = LocalContext.current
    val millis = message.optLong("durationMs", -1)
    val end = message.optLong("finishedAt", 0)
    if (millis < 0 || end <= 0) return
    val label = remember(millis, end, context) {
        val duration = durationText(millis)
        val time = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(end))
        "Trabalhou por $duration • $time"
    }
    Text(label, Modifier.padding(vertical = 2.dp), color = Ink.Muted, style = MaterialTheme.typography.labelMedium)
}

@Composable private fun UserMessage(message: JSONObject, text: String, edit: ((String) -> Unit)?) {
    var expanded by rememberSaveable(message.optString("id")) { mutableStateOf(false) }
    var overflow by remember(text) { mutableStateOf(false) }
    val preview = remember(text) { text.take(2500) }
    val hasMore = preview.length < text.length || overflow
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        val bubbleWidth = minOf(520.dp, maxWidth * .87f)
        val bubble: @Composable () -> Unit = {
            Surface(
                modifier = Modifier.widthIn(max = bubbleWidth),
                color = Ink.Control,
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    if (text.isNotEmpty()) {
                        if (expanded) MarkdownBody(text, selectable = false)
                        else Text(preview, style = MaterialTheme.typography.bodyLarge, maxLines = 5,
                            overflow = TextOverflow.Ellipsis, onTextLayout = { overflow = it.hasVisualOverflow })
                    }
                    message.optJSONArray("files")?.let { files ->
                        for (i in 0 until files.length()) {
                            Text(files.optString(i), color = Ink.Link, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (expanded || hasMore) {
                        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                            Text(if (expanded) "Mostrar menos" else "Mostrar mais", color = Ink.Link)
                            Symbol(R.drawable.symbol_expand_more, null,
                                Modifier.padding(start = 4.dp).size(18.dp).rotate(if (expanded) 180f else 0f), Ink.Link)
                        }
                    }
                }
            }
        }
        if (edit == null && text.isEmpty()) bubble()
        else MessageActions(text, outgoing = true, edit = edit?.let { action -> { action(text) } }, content = bubble)
    }
}

private fun durationText(millis: Long): String {
    val seconds = (millis / 1000).coerceAtLeast(0)
    return buildList {
        if (seconds >= 3600) add("${seconds / 3600}h")
        if (seconds >= 60) add("${seconds / 60 % 60}m")
        add("${seconds % 60}s")
    }.joinToString(" ")
}

@Composable private fun DeviceActionGroup(entries: List<JSONObject>, active: Boolean, stop: (String, String?) -> Unit) {
    var expanded by rememberSaveable(entries.first().optString("id")) { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "Ações do dispositivo")
    Surface(color = Ink.Surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Symbol(R.drawable.symbol_terminal, null, color = Ink.Link)
                Column(Modifier.weight(1f)) {
                    Text(if (active) "Codex está controlando o dispositivo…" else "Codex controlou o dispositivo", style = MaterialTheme.typography.bodyMedium)
                    Text("${entries.size} ${if (entries.size == 1) "ação" else "ações"}", color = Ink.Muted, style = MaterialTheme.typography.bodySmall)
                }
                if (active) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Symbol(R.drawable.symbol_expand_more, null, Modifier.rotate(rotation), Ink.Muted)
            }
            AnimatedVisibility(expanded) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    entries.forEach { entry ->
                        val raw = entry.optString("text")
                        val action = runCatching { JSONObject(raw).optString("action") }.getOrDefault("")
                        val label = when (action) {
                            "screenshot" -> "Capturou a tela"
                            "tap" -> "Tocou na tela"
                            "long_press" -> "Segurou na tela"
                            "swipe" -> "Deslizou na tela"
                            "home" -> "Abriu a tela inicial"
                            "back" -> "Voltou"
                            "open_app" -> "Abriu um aplicativo"
                            "speak" -> "Atualizou o indicador"
                            else -> raw
                        }
                        val failed = entry.optString("status") in setOf("failed", "interrupted", "declined")
                        Text((if (failed) "Falhou: " else "") + label, style = MaterialTheme.typography.bodySmall, color = if (failed) MaterialTheme.colorScheme.error else Ink.Muted)
                        if (entry.optString("status") in setOf("inProgress", "in_progress"))
                            TextButton(onClick = { stop(entry.optString("id"), entry.string("environment")) }) { Text("Interromper") }
                    }
                }
            }
        }
    }
}

@Composable private fun MiniShell(command: JSONObject, stop: (String, String?) -> Unit) {
    val latestLines = remember(command) {
        command.string("output")?.takeLast(1000)?.trimEnd()?.lineSequence()?.filter { it.isNotBlank() }
            ?.toList()?.takeLast(2)?.joinToString("\n").orEmpty()
    }
    CommandExecution(command, livePreview = latestLines.ifBlank { "Aguardando saída…" }, stop = stop)
    Spacer(Modifier.height(6.dp))
}

@Composable internal fun CommandExecution(command: JSONObject, livePreview: String? = null,
    stop: ((String, String?) -> Unit)? = null, initiallyOpen: Boolean = false) {
    var expanded by rememberSaveable(command.string("id")) { mutableStateOf(initiallyOpen) }
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "output")
    val body = command.string("text").orEmpty()
    val output = command.string("output")
    val code = command.string("exit")
    val running = command.string("status") in setOf("inProgress", "in_progress")
    val start = command.optLong("startedAt", -1)
    val elapsed by produceState(-1L, start, running, command.optLong("durationMs", -1)) {
        value = command.optLong("durationMs", -1)
        while (running && start > 0) {
            value = System.currentTimeMillis() - start
            kotlinx.coroutines.delay(1000)
        }
    }
    val status = when (command.string("status")) {
        "completed" -> if (code != null && code != "0") "Saiu com código $code" else "Concluído"
        "failed" -> if (code == null) "Falhou" else "Falhou · código $code"
        "declined" -> "Recusado"
        "interrupted" -> "Interrompido"
        "inProgress", "in_progress" -> "Executando"
        else -> "Bash"
    }
    Surface(
        color = Ink.Surface, shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = if (expanded) "Recolher saída" else "Mostrar saída") { expanded = !expanded }
                    .semantics { stateDescription = if (expanded) "Saída expandida" else "Saída recolhida" }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Symbol(R.drawable.symbol_terminal, null, color = Ink.Link)
                Column(Modifier.weight(1f)) {
                    Text(body.ifBlank { "Executando comando" }, style = mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val environment = command.string("environment") ?: "Ubuntu"
                    val details = listOfNotNull(environment, status, elapsed.takeIf { it >= 0 }?.let(::durationText),
                        code?.takeIf { it.toIntOrNull() != null }?.let { "Saída $it" })
                    Text(details.joinToString(" · "), color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
                }
                Symbol(R.drawable.symbol_expand_more, null, Modifier.rotate(rotation), Ink.Muted)
            }
            if (running && stop != null && (expanded || livePreview != null)) {
                TextButton(onClick = { stop(command.optString("id"), command.string("environment")) },
                    modifier = Modifier.padding(horizontal = 12.dp)) {
                    Text(if (command.string("environment") in setOf("ADB shell", "Ubuntu · Credencial"))
                        "Interromper execução" else "Interromper turno", color = Ink.Link)
                }
            }
            if (!expanded && livePreview != null) {
                Text(livePreview, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                    maxLines = 2, overflow = TextOverflow.Ellipsis, style = mono, color = Ink.Muted)
            }
            AnimatedVisibility(expanded) {
                val content = if (livePreview == null) Modifier else Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState())
                Column(content.padding(horizontal = 7.dp).padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HorizontalDivider(color = Ink.Divider)
                    if (body.isNotBlank()) CodePanel("Comando", body)
                    if (command.optBoolean("truncated")) Text("Mostrando o fim da saída.", Modifier.padding(10.dp), color = Ink.Muted)
                    if (output != null) CodePanel("Saída", output)
                    else Text(if (status == "Executando") "Aguardando saída…" else "Sem saída.",
                        Modifier.padding(10.dp), color = Ink.Muted)
                }
            }
        }
    }
}

@Composable private fun Approval(request: JSONObject, vm: MobileViewModel) {
    val params = request.optJSONObject("params")
    if (request.optString("method").endsWith("/requestUserInput")) {
        QuestionCard(request, vm)
        return
    }
    Surface(Modifier.fillMaxWidth().padding(bottom = 7.dp), color = Ink.Surface, shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.padding(12.dp)) {
            val target = params?.string("target")
            val credential = params?.string("name")
            Text(when {
                credential != null -> "Usar a credencial +$credential?"
                target != null -> "Permitir execução em $target?"
                else -> "Aprovar ação do Codex?"
            }, style = MaterialTheme.typography.titleMedium)
            params?.string("cwd")?.let { Text(it, style = mono, color = Ink.Muted) }
            val command = params?.string("command") ?: params?.string("reason") ?: params?.string("grantRoot") ?: "Permissão para alterar arquivos"
            if (target == null) Text(command, style = mono, maxLines = 4, overflow = TextOverflow.Ellipsis)
            else Text(command, Modifier.heightIn(max = 120.dp).verticalScroll(rememberScrollState()), style = mono)
            Row {
                TextButton(onClick = { vm.approve(request.optString("id"), false) }) { Text("Recusar") }
                if (target == "Controle do dispositivo") {
                    TextButton(onClick = { vm.requestDeviceControl(request) }) { Text("Liberar controle") }
                } else TextButton(onClick = { vm.approve(request.optString("id"), true) }) { Text("Permitir") }
            }
        }
    }
}

@Composable private fun QuestionCard(request: JSONObject, vm: MobileViewModel) {
    val questions = request.optJSONObject("params")?.optJSONArray("questions").objects()
    var editing by rememberSaveable(request.optString("id")) { mutableStateOf(false) }
    val answers = remember(request.optString("id")) { mutableStateMapOf<String, String>() }
    Button(onClick = { editing = true }, modifier = Modifier.fillMaxWidth()) {
        Text(if (questions.size == 1) "Responder pergunta do Codex" else "Responder perguntas do Codex")
    }
    if (editing) AlertDialog(
        onDismissRequest = { editing = false },
        title = { Text("Perguntas do Codex") },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                questions.forEach { question ->
                    val id = question.optString("id")
                    val options = question.optJSONArray("options").objects()
                    Text(question.optString("question"), style = MaterialTheme.typography.titleSmall)
                    options.forEach { option ->
                        val label = option.optString("label")
                        Row(Modifier.fillMaxWidth().clickable { answers[id] = label }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(answers[id] == label, onClick = null, modifier = Modifier.padding(8.dp))
                            Column(Modifier.padding(8.dp)) {
                                Text(label)
                                option.string("description")?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                    if (options.isEmpty() || question.optBoolean("isOther")) OutlinedTextField(
                        value = answers[id].orEmpty(), onValueChange = { answers[id] = it.take(4000) },
                        label = { Text("Resposta") }, modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = questions.all { !answers[it.optString("id")].isNullOrBlank() },
                onClick = { vm.answerQuestion(request, answers.toMap()); editing = false }) { Text("Enviar respostas") }
        },
        dismissButton = { TextButton(onClick = { vm.answerQuestion(request, null); editing = false }) { Text("Pular") } }
    )
}
