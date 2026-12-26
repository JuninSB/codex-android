package local.codex.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import local.codex.mobile.R
import local.codex.mobile.core.*

@Composable internal fun ProjectPreview(chat: String, vm: MobileViewModel, initial: String?, dismiss: () -> Unit) {
    var input by remember { mutableStateOf(initial ?: "http://127.0.0.1:") }
    var url by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Ink.Background) {
            Column(Modifier.safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = dismiss) { Symbol(R.drawable.symbol_close, "Encerrar prévia") }
                    Text("Prévia local", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (url != null) IconButton(onClick = { vm.preview?.view?.reload() }) { Symbol(R.drawable.symbol_refresh, "Recarregar") }
                }
                if (url == null) Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Inicie o servidor do projeto no Ubuntu. Enquanto esta tela estiver aberta, o Codex poderá ler a página, clicar, preencher campos e capturar a prévia nesta porta.", color = Ink.Muted)
                    OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), label = { Text("Endereço do projeto") }, singleLine = true)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Button(onClick = {
                        val value = input.trim().replaceFirst("http://localhost:", "http://127.0.0.1:")
                        runCatching { localProjectPort(value) }.onSuccess { url = value }.onFailure { error = it.message }
                    }) { Text("Abrir e permitir testes") }
                } else {
                    val context = LocalContext.current
                    val browser = remember(url) { runCatching { ProjectBrowser(context, chat, checkNotNull(url)) }.getOrNull() }
                    if (browser == null) Text("WebView indisponível neste aparelho.")
                    else {
                        DisposableEffect(browser) {
                            vm.preview = browser
                            onDispose { if (vm.preview === browser) vm.preview = null }
                        }
                        Text("127.0.0.1:${localProjectPort(checkNotNull(url))}  ·  Controle do agente ativo",
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = Ink.Link, style = MaterialTheme.typography.bodySmall)
                        AndroidView(factory = { browser.view }, modifier = Modifier.fillMaxSize(), onRelease = { browser.close() })
                    }
                }
            }
        }
    }
}
