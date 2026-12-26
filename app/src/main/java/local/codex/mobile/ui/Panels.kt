package local.codex.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt
import local.codex.mobile.BuildConfig
import local.codex.mobile.R
import local.codex.mobile.core.MobileState
import local.codex.mobile.core.MobileViewModel
import local.codex.mobile.core.contextRemaining
import local.codex.mobile.core.objects
import local.codex.mobile.core.string
import org.json.JSONObject

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable internal fun ConversationList(
    state: MobileState,
    create: () -> Unit,
    select: (String) -> Unit,
    settings: () -> Unit,
    search: () -> Unit,
    vm: MobileViewModel,
    modifier: Modifier = Modifier
) {
    var archived by rememberSaveable { mutableStateOf(false) }
    var projects by rememberSaveable { mutableStateOf(false) }
    var project by rememberSaveable { mutableStateOf<String?>(null) }
    var chatOptions by remember { mutableStateOf<JSONObject?>(null) }
    chatOptions?.let { selected -> ConversationActions(selected, vm) { chatOptions = null } }
    val saved = remember(state.chats) { state.chats.mapTo(HashSet()) { it.optString("id") } }
    val local = remember(state.queue, saved) {
        state.queue.distinctBy { it.chat }.filterNot { it.chat in saved }.map {
            JSONObject().put("id", it.chat).put("title", it.text.take(64).ifBlank { "Nova conversa" })
        }
    }
    val groups = remember(state.chats, local, archived, projects) {
        (local + state.chats).filter { it.optBoolean("archived") == archived }.groupBy { chat ->
            if (projects) chat.string("cwd")?.takeUnless { it.substringAfterLast('/') == chat.string("id") }.orEmpty()
            else if (chat.optBoolean("pinned")) "Fixadas" else "Recentes"
        }
    }
    val hasArchives = remember(state.chats) { state.chats.any { it.optBoolean("archived") } }
    val folder = project
    Column(modifier.fillMaxHeight().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Codex", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            ControlButton(R.drawable.symbol_search, "Buscar conversas", search)
        }
        DrawerAction(if (projects) "Todas as conversas" else "Projetos", R.drawable.symbol_folder) {
            projects = !projects
            project = null
        }
        if (archived || hasArchives) DrawerAction(if (archived) "Ver ativas" else "Arquivadas",
            R.drawable.symbol_folder_open) {
            archived = !archived
            project = null
        }
        HorizontalDivider(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), color = Ink.Divider)
        if (folder != null) DrawerAction("Voltar aos projetos", R.drawable.symbol_arrow_back) { project = null }
        key(projects, archived, folder) {
            LazyColumn(Modifier.weight(1f)) {
                if (projects && folder == null) {
                    items(groups.keys.toList(), key = { "dir:$it" }) { path ->
                        val label = path.substringAfterLast('/').ifBlank { "Conversas avulsas" }
                        ListItem(
                            modifier = Modifier.clickable { project = path },
                            headlineContent = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = if (path.isNotEmpty()) {{ Text(path, maxLines = 1, overflow = TextOverflow.Ellipsis) }} else null,
                            leadingContent = { Symbol(R.drawable.symbol_folder, null, color = Ink.Muted) },
                            trailingContent = { Text(groups[path].orEmpty().size.toString()) },
                            colors = ListItemDefaults.colors(containerColor = Ink.Surface)
                        )
                    }
                } else {
                    for (group in if (folder == null) listOf("Fixadas", "Recentes") else listOf(folder)) {
                        val chats = groups[group].orEmpty()
                        if (chats.isEmpty()) continue
                        item(key = "group:$group") { SectionLabel(group.ifBlank { "Conversas avulsas" }) }
                        items(chats, key = { it.getString("id") }) { chat ->
                            val id = chat.getString("id")
                            val active = id == state.active
                            val canManage = state.connected && !state.busy && id in saved
                            Surface(shape = RoundedCornerShape(14.dp), color = if (active) Ink.Control else Ink.Surface) {
                                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).combinedClickable(
                                    onClick = { select(id) }, onLongClickLabel = "Opções da conversa",
                                    onLongClick = if (canManage) ({ chatOptions = chat }) else null
                                ).semantics { selected = active }.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(chat.string("title") ?: "Nova conversa", Modifier.weight(1f),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (chat.optBoolean("running")) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                }
                            }
                        }
                    }
                }
                if (groups.isEmpty() || (folder != null && folder !in groups)) item {
                    Text(if (archived) "Nenhuma conversa arquivada." else "Nenhuma conversa aqui.",
                        Modifier.padding(12.dp), color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        HorizontalDivider(color = Ink.Divider)
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Button(onClick = create, contentPadding = PaddingValues(horizontal = 16.dp),
                modifier = Modifier.heightIn(min = 48.dp).weight(1f, fill = false)) {
                Symbol(R.drawable.symbol_add, null, Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text("Nova conversa")
            }
            Spacer(Modifier.width(12.dp))
            IconButton(onClick = settings) { Symbol(R.drawable.symbol_settings, "Configurações") }
        }
    }
}

@Composable private fun DrawerAction(label: String, icon: Int, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
        .clickable(onClick = action).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Symbol(icon, null, Modifier.size(22.dp))
        Text(label)
    }
}

@Composable internal fun SectionLabel(label: String) {
    Text(label, Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 8.dp).semantics { heading() },
        color = Ink.Muted, style = MaterialTheme.typography.labelLarge)
}

@Composable internal fun PanelSearch(query: String, hint: String, change: (String) -> Unit) {
    TextField(query, onValueChange = change, singleLine = true, placeholder = { Text(hint) },
        leadingIcon = { Symbol(R.drawable.symbol_search, null, color = Ink.Muted) },
        trailingIcon = if (query.isEmpty()) null else {{
            IconButton(onClick = { change("") }) { Symbol(R.drawable.symbol_close, "Limpar") }
        }},
        shape = RoundedCornerShape(28.dp), colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            focusedContainerColor = Ink.Control, unfocusedContainerColor = Ink.Control),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ConfigurationSheet(state: MobileState, dismiss: () -> Unit, apply: (String, String) -> Unit) {
    val originalModel = (state.chat?.string("model") ?: if (state.active == null) state.preferredModel else null).orEmpty()
    val originalEffort = (state.chat?.string("effort") ?: if (state.active == null) state.preferredEffort else null).orEmpty()
    var model by rememberSaveable { mutableStateOf(originalModel) }
    var effort by rememberSaveable { mutableStateOf(originalEffort) }
    var showAdditional by rememberSaveable { mutableStateOf(false) }
    val catalog = state.catalog.filter { showAdditional || !it.optBoolean("hidden") || it.string("model") == model }
        .mapNotNull { entry -> entry.string("model")?.let { it to (entry.string("displayName") ?: it) } }
    val hasAdditional = state.catalog.any { it.optBoolean("hidden") && it.string("model") != model }
    val modelEntry = state.catalog.firstOrNull { it.string("model") == model }
        ?: state.catalog.firstOrNull { model.isBlank() && it.optBoolean("isDefault") }
    val efforts = modelEntry?.optJSONArray("supportedReasoningEfforts").objects().mapNotNull { entry ->
        entry.string("reasoningEffort")?.let { it to effortName(it) }
    }

    ModalBottomSheet(onDismissRequest = dismiss, containerColor = Ink.Surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 16.dp)) {
            Text("Configurar conversa", Modifier.padding(start = 4.dp, bottom = 14.dp), style = MaterialTheme.typography.titleLarge)
            Surface(color = Ink.Elevated, shape = RoundedCornerShape(16.dp)) {
                Column {
                    ConfigurationRow("Modelo", modelEntry?.string("displayName") ?: model.ifBlank { "Padrão" },
                        catalog, modelEntry?.string("model") ?: model) {
                        if (it != (modelEntry?.string("model") ?: model)) {
                            model = it
                            effort = ""
                        }
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 15.dp), color = Ink.Divider)
                    ConfigurationRow("Esforço", if (effort.isEmpty()) "Padrão" else effortName(effort),
                        if (efforts.isEmpty()) emptyList() else listOf("" to "Padrão do modelo") + efforts, effort) {
                        effort = it
                    }
                }
            }
            if (hasAdditional) TextButton(onClick = { showAdditional = !showAdditional }) {
                Text(if (showAdditional) "Ocultar modelos adicionais" else "Mostrar modelos adicionais")
            }
            if (state.catalogLoading && catalog.isEmpty()) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 10.dp), color = Ink.Accent)
            } else if (catalog.isEmpty()) {
                Text("Catálogo indisponível.", Modifier.padding(start = 4.dp, top = 10.dp), color = Ink.Muted)
            }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    if (model == originalModel && effort == originalEffort) dismiss()
                    else apply(model.ifBlank { modelEntry?.string("model").orEmpty() }, effort)
                },
                enabled = state.connected && !state.busy && !state.running,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text("Concluir") }
        }
    }
}

@Composable private fun ConfigurationRow(
    label: String, value: String, options: List<Pair<String, String>>,
    selected: String, choose: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = { Text(label) },
            trailingContent = {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(value, Modifier.widthIn(max = 170.dp), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = Ink.Muted)
                    Symbol(R.drawable.symbol_expand_more, null, color = Ink.Muted)
                }
            },
            modifier = Modifier.clickable(enabled = options.isNotEmpty()) { expanded = true },
            colors = ListItemDefaults.colors(containerColor = Ink.Elevated)
        )
        Box(Modifier.align(Alignment.BottomEnd)) {
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
                modifier = Modifier.widthIn(max = 265.dp).heightIn(max = 360.dp)) {
                for ((key, name) in options) {
                    DropdownMenuItem(
                        text = { Text(name) },
                        trailingIcon = if (key == selected) {
                            { Symbol(R.drawable.symbol_check, "Selecionado", color = Ink.Link) }
                        } else null,
                        onClick = { expanded = false; choose(key) },
                        modifier = Modifier.semantics { this.selected = key == selected }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun AttachmentSheet(dismiss: () -> Unit, open: (String) -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss, containerColor = Ink.Surface) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            listOf(
                Triple("files", "Arquivos", R.drawable.symbol_attach_file),
                Triple("images", "Imagens", R.drawable.symbol_image),
                Triple("camera", "Tirar foto", R.drawable.symbol_camera),
                Triple("directories", "Pastas", R.drawable.symbol_folder_open)
            ).forEach { (mode, label, icon) ->
                ListItem(
                    modifier = Modifier.clickable { open(mode) },
                    headlineContent = { Text(label) },
                    supportingContent = when (mode) {
                        "directories" -> { { Text("Mencionar sem mudar de projeto") } }
                        "files" -> { { Text("Acima de 25 MB, incluir o caminho") } }
                        else -> null
                    },
                    leadingContent = {
                        Surface(shape = RoundedCornerShape(20.dp), color = Ink.Control) {
                            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Symbol(icon, null, Modifier.size(21.dp)) }
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = Ink.Surface)
                )
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable internal fun Explorer(
    state: MobileState,
    vm: MobileViewModel,
    mode: String,
    shared: Boolean,
    back: () -> Unit,
    storage: () -> Unit,
    initialFile: String? = null
) {
    val project = mode == "projects"
    val mentionDirectory = mode == "directories"
    val browse = mode == "browse"
    val root = if (shared) "/sdcard" else "/root/Projetos"
    var location by rememberSaveable { mutableStateOf(initialFile?.substringBeforeLast('/')?.ifBlank { "/" }
        ?: state.chat?.string("cwd") ?: root) }
    var filePreview by rememberSaveable { mutableStateOf(initialFile) }
    var folderDialog by rememberSaveable { mutableStateOf(false) }
    var folderName by rememberSaveable { mutableStateOf("") }
    var creationError by rememberSaveable { mutableStateOf<String?>(null) }
    var externalError by remember { mutableStateOf<String?>(null) }
    var showVolumes by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    var hidden by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val folder = state.folders
    val resolved = folder?.string("location")
    val sectionTitle = when (mode) {
        "images" -> "Imagens"
        "files" -> "Anexar arquivos"
        "directories" -> "Mencionar pasta"
        "browse" -> "Arquivos"
        else -> "Projetos"
    }
    var menu by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable(location) { mutableStateOf("") }
    val listState = rememberLazyListState()
    val matches by key(folder, filter) { produceState<Pair<List<String>, List<String>>?>(null) {
        value = null
        if (folder != null) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val term = filter.trim()
            fun names(key: String): List<String> {
                val entries = folder.optJSONArray(key) ?: return emptyList()
                return buildList {
                    for (index in 0 until entries.length()) {
                        val name = entries.getString(index)
                        if (term.isEmpty() || name.contains(term, ignoreCase = true)) add(name)
                    }
                }
            }
            names("folders") to names("files")
        }
    } }
    LaunchedEffect(location, hidden, shared, state.connected) {
        vm.folders(location, hidden, mode)
        externalError = null
    }
    LaunchedEffect(location, filter) { listState.scrollToItem(0) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { PageTitle(sectionTitle, back) }
            IconButton(onClick = { searching = !searching; filter = "" }) {
                Symbol(if (searching) R.drawable.symbol_close else R.drawable.symbol_search,
                    if (searching) "Fechar filtro" else "Buscar nesta pasta")
            }
            Box {
                IconButton(onClick = { menu = true }) { Symbol(R.drawable.symbol_ellipsis, "Opções da pasta") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Nova pasta") }, enabled = state.connected && resolved != null && !state.busy,
                        leadingIcon = { Symbol(R.drawable.symbol_add, null) }, onClick = {
                            menu = false
                            folderName = ""
                            creationError = null
                            folderDialog = true
                        })
                    DropdownMenuItem(text = { Text("Mostrar ocultos") }, onClick = { hidden = !hidden; menu = false },
                        trailingIcon = { Checkbox(hidden, onCheckedChange = null) })
                    DropdownMenuItem(text = { Text("Atualizar") }, onClick = {
                        menu = false
                        vm.folders(location, hidden, mode)
                    })
                    HorizontalDivider(color = Ink.Divider)
                    DropdownMenuItem(text = { Text("Projetos do Ubuntu") }, onClick = { location = "/root/Projetos"; menu = false })
                    if (shared) {
                        DropdownMenuItem(text = { Text("Armazenamento do Android") }, onClick = { location = root; menu = false })
                        DropdownMenuItem(text = { Text("Outros volumes") }, onClick = { showVolumes = true; menu = false })
                    }
                    state.chat?.string("cwd")?.let { cwd ->
                        DropdownMenuItem(text = { Text("Projeto atual") }, onClick = { location = cwd; menu = false })
                    }
                    if (externalFolderUri(resolved ?: location) != null) {
                        DropdownMenuItem(text = { Text("Abrir em outro explorador") }, onClick = {
                            menu = false
                            externalError = try {
                                openExternalFolder(context, resolved ?: location)
                                null
                            } catch (_: android.content.ActivityNotFoundException) { "Explorador externo indisponível." }
                              catch (_: SecurityException) { "O Android recusou o acesso à pasta." }
                        })
                    }
                }
            }
        }
        if (searching) PanelSearch(filter, "Filtrar nesta pasta") { filter = it }
        FolderTrail(resolved ?: location) { location = it }
        if (selected.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("${selected.size} de 20 arquivos", Modifier.weight(1f), color = Ink.Muted, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { selected = arrayListOf() }) { Text("Limpar", color = Ink.Link) }
        }
        externalError?.let { Text(it, Modifier.padding(horizontal = 18.dp), color = MaterialTheme.colorScheme.error) }
        HorizontalDivider(color = Ink.Divider)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
            state.folderError?.let { error ->
                item { Text(error, Modifier.padding(18.dp), color = MaterialTheme.colorScheme.error) }
            }
            val result = matches
            if (!state.connected) item { Text("Aguardando conexão…", Modifier.padding(18.dp), color = Ink.Muted) }
            else if (folder != null && resolved != null && result != null) {
                val parent = folder.string("parent")
                if (parent != null && parent != resolved) item {
                    FolderRow("Pasta acima", R.drawable.symbol_arrow_back) { location = parent }
                }
                val (folders, files) = result
                items(folders, key = { "dir:$it" }) { dir ->
                    FolderRow(dir, R.drawable.symbol_folder) { location = resolved.trimEnd('/') + "/" + dir }
                }
                items(files, key = { "file:$it" }) { file ->
                    val filePath = resolved.trimEnd('/') + "/" + file
                    val checked = filePath in selected
                    val toggle: () -> Unit = {
                        if (browse) filePreview = filePath
                        else if (checked || selected.size < 20) selected = ArrayList(
                            if (checked) selected - filePath else selected + filePath
                        )
                    }
                    ListItem(
                        modifier = Modifier.clickable(onClick = toggle).semantics { this.selected = checked },
                        headlineContent = { Text(file) },
                        leadingContent = { Symbol(artifactSymbol(file), null, color = Ink.Link) },
                        trailingContent = {
                            if (browse) Symbol(R.drawable.symbol_chevron_right, null, color = Ink.Muted)
                            else Checkbox(checked, onCheckedChange = null)
                        },
                        colors = ListItemDefaults.colors(containerColor = Ink.Background)
                    )
                }
                if (files.isEmpty() && folders.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(30.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Symbol(R.drawable.symbol_folder_open, null, Modifier.size(34.dp), color = Ink.Muted)
                        Text(when {
                            filter.isNotBlank() -> "Nenhum resultado nesta pasta."
                            project || mentionDirectory -> "Nenhuma subpasta."
                            else -> "Nenhum item disponível."
                        }, color = Ink.Muted)
                        TextButton(enabled = !state.busy, onClick = {
                            folderName = ""
                            creationError = null
                            folderDialog = true
                        }) { Text("Nova pasta", color = Ink.Link) }
                    }
                }
            } else if (state.folderError == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
        if (!shared) TextButton(onClick = storage, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Habilitar pastas do Android", color = Ink.Link)
        }
        if (!browse) Button(onClick = {
            if (project) resolved?.let { vm.chooseFolder(it, back) }
            else if (mentionDirectory) resolved?.let { vm.attach(listOf(it), back) }
            else vm.attach(selected, back)
        }, enabled = (if (project || mentionDirectory) resolved != null else selected.isNotEmpty()) &&
            state.connected && !state.busy && (!project || !state.running),
            modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 48.dp)) {
            Text(if (project) "Usar esta pasta" else if (mentionDirectory) "Mencionar esta pasta" else "Anexar (${selected.size})")
        }
    }
    if (showVolumes) {
        val manager = context.getSystemService(android.os.storage.StorageManager::class.java)
        val volumes = manager?.storageVolumes.orEmpty().filter {
            it.state == android.os.Environment.MEDIA_MOUNTED || it.state == android.os.Environment.MEDIA_MOUNTED_READ_ONLY
        }
        AlertDialog(onDismissRequest = { showVolumes = false }, title = { Text("Volumes do Android") },
            text = {
                Column {
                    if (volumes.isEmpty()) Text("Nenhum volume disponível.")
                    volumes.forEach { volume ->
                        val address = if (volume.isPrimary) "/sdcard" else volume.directory?.absolutePath
                        TextButton(enabled = address != null, onClick = {
                            if (address != null) location = address
                            showVolumes = false
                        }) { Text(volume.getDescription(context)) }
                    }
                }
            }, confirmButton = { TextButton(onClick = { showVolumes = false }) { Text("Fechar") } })
    }
    filePreview?.let { path ->
        ArtifactDialog(path, openDirectory = { directory ->
            location = directory
            filePreview = null
        }) { filePreview = null }
    }
    if (folderDialog) AlertDialog(
        onDismissRequest = { if (!state.busy) folderDialog = false },
        title = { Text("Nova pasta") },
        text = {
            OutlinedTextField(folderName, { folderName = it; creationError = null },
                label = { Text("Nome da pasta") }, singleLine = true, isError = creationError != null,
                supportingText = { creationError?.let { Text(it) } })
        },
        confirmButton = {
            TextButton(enabled = state.connected && !state.busy && folderName.isNotBlank() && resolved != null,
                onClick = {
                    resolved?.let { parent ->
                        vm.createFolder(parent, folderName, mode, hidden, { folderDialog = false }, { creationError = it })
                    }
                }) { Text("Criar") }
        },
        dismissButton = { TextButton(enabled = !state.busy, onClick = { folderDialog = false }) { Text("Cancelar") } }
    )
}

private fun artifactSymbol(file: String) = when (file.substringAfterLast('.', "").lowercase()) {
    "png", "jpg", "jpeg", "webp", "gif", "avif", "svg" -> R.drawable.symbol_image
    "css", "js", "ts", "tsx", "py", "kt", "html", "rs", "java", "cpp", "json", "toml" -> R.drawable.symbol_code
    "sh", "bash", "zsh" -> R.drawable.symbol_terminal
    else -> R.drawable.symbol_description
}

@Composable private fun FolderTrail(path: String, navigate: (String) -> Unit) {
    val segments = remember(path) {
        val roots = listOf("/root/Projetos", "/sdcard", "/storage/emulated/0", "/storage", "/mnt/data",
            "/root/.codex/generated_images")
        val root = roots.firstOrNull { path == it || path.startsWith("$it/") } ?: path
        buildList {
            var prefix = root
            add(root to root)
            for (segment in path.removePrefix(root).split('/').filter(String::isNotEmpty)) {
                prefix += "/$segment"
                add(segment to prefix)
            }
        }
    }
    val scroll = rememberScrollState()
    LaunchedEffect(path, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        segments.forEachIndexed { index, (label, target) ->
            if (index > 0) Symbol(R.drawable.symbol_chevron_right, null, Modifier.size(16.dp), color = Ink.Muted)
            TextButton(onClick = { navigate(target) }, enabled = path != target,
                modifier = Modifier.heightIn(min = 48.dp)) {
                Text(label, color = if (path == target) Ink.Text else Ink.Link)
            }
        }
    }
}

@Composable private fun FolderRow(label: String, icon: Int, open: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = open),
        headlineContent = { Text(label) },
        leadingContent = { Symbol(icon, null, color = Ink.Link) },
        trailingContent = { Symbol(R.drawable.symbol_chevron_right, null, color = Ink.Muted) },
        colors = ListItemDefaults.colors(containerColor = Ink.Background)
    )
}

@Composable internal fun PageTitle(label: String, back: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = back) { Symbol(R.drawable.symbol_arrow_back, "Voltar") }
        Text(label, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.titleLarge)
    }
}

@Composable internal fun Settings(state: MobileState, back: () -> Unit, usage: () -> Unit, storage: () -> Unit, logout: () -> Unit, connectTermux: () -> Unit, connectShizuku: () -> Unit, background: Boolean, setBackground: (Boolean) -> Unit, repair: () -> Unit, vm: MobileViewModel) {
    var confirm by remember { mutableStateOf(false) }
    var confirmRepair by remember { mutableStateOf(false) }
    var integrations by rememberSaveable { mutableStateOf(false) }
    if (integrations) IntegrationsSheet(state, vm) { integrations = false }
    Column(Modifier.fillMaxSize()) {
        PageTitle("Configurações", back)
        Column(Modifier.weight(1f).align(Alignment.CenterHorizontally).widthIn(max = 680.dp)
            .fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
            SettingsGroup("Conta") {
                state.account?.let { account ->
                    account.string("email")?.let { email ->
                        SettingsRow(email, account.string("planType"), R.drawable.symbol_account_circle)
                    }
                }
                SettingsRow("Uso e ambiente", "Limites, contexto e modelo", R.drawable.symbol_bar_chart, usage)
            }
            SettingsGroup("Execução") {
                ListItem(
                    modifier = Modifier.clickable { setBackground(!background) },
                    headlineContent = { Text("Segundo plano") },
                    supportingContent = { Text("Manter o Ubuntu ativo com uma notificação") },
                    leadingContent = { Symbol(R.drawable.symbol_refresh, null) },
                    trailingContent = { Switch(checked = background, onCheckedChange = null) },
                    colors = ListItemDefaults.colors(containerColor = Ink.Surface)
                )
                SettingsRow("Integrações", "MCP, skills e Context Mode", R.drawable.symbol_tune) { integrations = true }
                SettingsRow("Pastas do Android", "Armazenamento compartilhado", R.drawable.symbol_folder_open, storage)
                SettingsRow("Conectar Termux", "Terminal do Android", R.drawable.symbol_terminal, connectTermux)
                SettingsRow("Conectar Shizuku", "Comandos via ADB", R.drawable.symbol_terminal, connectShizuku)
            }
            SettingsGroup("Manutenção") {
                SettingsRow("Reparar ambiente", "Reinstala o Ubuntu e mantém a home e os chats",
                    R.drawable.symbol_refresh) { confirmRepair = true }
                state.startup?.let { StartupShell(it) }
                if (state.account != null) SettingsRow("Sair da conta", null, R.drawable.symbol_logout) { confirm = true }
            }
            Text("Codex Mobile ${BuildConfig.VERSION_NAME} · CLI ${BuildConfig.CODEX_RUNTIME_VERSION}",
                Modifier.align(Alignment.CenterHorizontally).padding(vertical = 18.dp),
                style = MaterialTheme.typography.bodySmall, color = Ink.Muted)
        }
    }
    if (confirmRepair) AlertDialog(
        onDismissRequest = { confirmRepair = false },
        title = { Text("Reparar ambiente?") },
        text = { Text("O Ubuntu será reinstalado. A home, os chats e um backup do ambiente anterior serão preservados. Ferramentas instaladas fora da home precisarão ser instaladas novamente. É necessário espaço livre para preparar a cópia.") },
        confirmButton = { TextButton(onClick = { confirmRepair = false; repair() }) { Text("Reparar") } },
        dismissButton = { TextButton(onClick = { confirmRepair = false }) { Text("Cancelar") } }
    )
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Sair da conta?") },
        text = { Text("Você pode entrar de novo para continuar usando suas conversas.") },
        confirmButton = { TextButton(onClick = { confirm = false; logout() }) { Text("Sair") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } }
    )
}

@Composable private fun SettingsGroup(label: String, content: @Composable ColumnScope.() -> Unit) {
    SectionLabel(label)
    Surface(Modifier.fillMaxWidth(), color = Ink.Surface, shape = MaterialTheme.shapes.medium) {
        Column(content = content)
    }
    Spacer(Modifier.height(6.dp))
}

@Composable private fun SettingsRow(title: String, detail: String?, icon: Int, action: (() -> Unit)? = null) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = detail?.let { { Text(it) } },
        leadingContent = { Symbol(icon, null, Modifier.size(22.dp)) },
        trailingContent = if (action != null) { { Symbol(R.drawable.symbol_chevron_right, null, color = Ink.Muted) } } else null,
        modifier = if (action != null) Modifier.clickable(onClick = action) else Modifier,
        colors = ListItemDefaults.colors(containerColor = Ink.Surface)
    )
}

@Composable internal fun Usage(state: MobileState, back: () -> Unit, vm: MobileViewModel) {
    val data = state.usage
    val rates = data?.optJSONObject("limits") ?: state.rateLimits
    val quota = rates?.optJSONObject("rateLimitsByLimitId")?.optJSONObject("codex") ?: rates?.optJSONObject("rateLimits")
    val usage = state.chat?.optJSONObject("usage")
    val total = usage?.optJSONObject("total")
    val used = usage?.optJSONObject("last")?.optLong("totalTokens", -1L) ?: -1L
    val window = usage?.optLong("modelContextWindow", -1L) ?: -1L
    val fmt = remember { NumberFormat.getIntegerInstance(Locale.forLanguageTag("pt-BR")) }
    var compact by rememberSaveable { mutableStateOf(false) }
    val id = state.active
    val canCompact = state.connected && !state.busy && !state.running && state.chat?.string("thread") != null
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 8.dp)) {
            Box(Modifier.weight(1f)) { PageTitle("Uso e ambiente", back) }
            IconButton(enabled = state.connected && !state.busy, onClick = vm::usage) {
                Symbol(R.drawable.symbol_refresh, "Atualizar uso")
            }
        }
        Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 680.dp).fillMaxWidth()
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            SettingsGroup("Limites restantes") {
                val windows = listOfNotNull(quota?.optJSONObject("primary"), quota?.optJSONObject("secondary"))
                    .filter { it.optDouble("usedPercent").isFinite() }
                if (windows.isEmpty()) Text(
                    if (!state.connected) "Aguardando conexão…" else "Sem limites informados pelo servidor.",
                    Modifier.padding(16.dp), color = Ink.Muted)
                windows.forEach { rate ->
                    val minutes = rate.optInt("windowDurationMins")
                    val name = when {
                        minutes == 10080 -> "Semanal"
                        minutes <= 0 -> "Limite"
                        minutes % 60 == 0 -> "${minutes / 60} h"
                        else -> "$minutes min"
                    }
                    val reset = rate.optLong("resetsAt").takeIf { it > 0 }?.let {
                        java.text.SimpleDateFormat("dd/MM 'às' HH:mm", Locale.forLanguageTag("pt-BR"))
                            .format(java.util.Date(it * 1000L))
                    }
                    UsageMeter(name, 100 - rate.optDouble("usedPercent"), reset?.let { "Renova em $it" })
                }
            }
            if (state.chat != null) SettingsGroup("Conversa atual") {
                if (used >= 0 && window > 0) {
                    UsageMeter("Contexto disponível", contextRemaining(window, used),
                        "${fmt.format(used)} de ${fmt.format(window)} tokens usados na última interação. Percentual calculado com a reserva de 12 mil tokens da CLI.")
                }
                if (total == null && used < 0) {
                    Text("O Codex ainda não informou o consumo desta conversa.",
                        Modifier.padding(16.dp), color = Ink.Muted)
                }
                if (total != null) {
                    for ((field, name) in listOf("inputTokens" to "Entrada", "cachedInputTokens" to "Entrada em cache",
                        "outputTokens" to "Saída", "reasoningOutputTokens" to "Raciocínio", "totalTokens" to "Total")) {
                        val value = total.optLong(field, -1L)
                        if (value >= 0) UsageValue(name, fmt.format(value))
                    }
                }
                state.chat.string("compactions")?.let { UsageValue("Compactações", it) }
                if (id != null && state.chat.string("thread") != null) {
                    TextButton(onClick = { compact = true }, enabled = canCompact,
                        modifier = Modifier.padding(horizontal = 8.dp)) { Text("Compactar contexto", color = Ink.Link) }
                }
            }
            SettingsGroup("Ambiente") {
                SettingsRow("Ubuntu · PRoot", state.chat?.string("model") ?: state.preferredModel, R.drawable.symbol_terminal)
                val project = state.chat?.string("cwd") ?: data?.string("workspace")
                if (project != null) SelectionContainer { SettingsRow("Pasta do projeto", project, R.drawable.symbol_folder) }
            }
        }
    }
    if (compact && id != null) AlertDialog(onDismissRequest = { compact = false },
        title = { Text("Compactar contexto?") },
        text = { Text("O Codex vai resumir o contexto da conversa para liberar espaço na janela do modelo.") },
        confirmButton = { TextButton(enabled = canCompact, onClick = { compact = false; vm.compact(id) }) { Text("Compactar") } },
        dismissButton = { TextButton(onClick = { compact = false }) { Text("Cancelar") } })
}

@Composable private fun UsageValue(name: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Ink.Muted)
        Text(value, style = mono)
    }
}

@Composable private fun UsageMeter(label: String, percent: Double, detail: String?) {
    val value = percent.coerceIn(0.0, 100.0)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f))
            Text("${value.roundToInt()}%", color = Ink.Link, style = MaterialTheme.typography.titleMedium)
        }
        LinearProgressIndicator(progress = { (value / 100).toFloat() }, modifier = Modifier.fillMaxWidth(),
            color = Ink.Accent, trackColor = Ink.Divider, gapSize = 0.dp, drawStopIndicator = {})
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = Ink.Muted)
    }
}
