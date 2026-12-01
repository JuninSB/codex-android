package local.codex.mobile.ui

import android.graphics.BitmapFactory
import android.os.Environment
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaPicker(shared: Boolean, busy: Boolean, dismiss: () -> Unit,
    grant: () -> Unit, attach: (List<String>) -> Unit) {
    var selected by remember { mutableStateOf(emptyList<String>()) }
    val pictures by produceState<List<File>?>(null, shared) {
        value = if (!shared) emptyList() else withContext(Dispatchers.IO) {
            val storage = Environment.getExternalStorageDirectory()
            val formats = setOf("jpg", "jpeg", "png", "gif", "webp")
            listOf("DCIM", "Pictures", "Download").asSequence().flatMap { folder ->
                File(storage, folder).walkTopDown().maxDepth(5)
                    .onEnter { !it.name.startsWith('.') && !File(it, ".nomedia").exists() }
                    .filter { it.isFile && !it.name.startsWith('.') && it.extension.lowercase() in formats }
                    .take(1500)
            }.sortedByDescending { it.lastModified() }.take(500).toList()
        }
    }
    ModalBottomSheet(onDismissRequest = dismiss, containerColor = Ink.Surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text("Imagens recentes", style = MaterialTheme.typography.titleLarge)
            if (!shared) TextButton(onClick = grant) { Text("Habilitar acesso às imagens do Android") }
            else if (pictures == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (pictures.orEmpty().isEmpty()) Text("Nenhuma imagem encontrada.")
            LazyVerticalGrid(GridCells.Adaptive(94.dp), modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(pictures.orEmpty(), key = { it.path }) { file ->
                    val preview by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, file) {
                        value = withContext(Dispatchers.IO) {
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(file.path, bounds)
                            var sample = 1
                            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 320) sample *= 2
                            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
                                inSampleSize = sample
                            })?.asImageBitmap()
                        }
                    }
                    val checked = file.path in selected
                    Box(Modifier.aspectRatio(1f).semantics { this.selected = checked }.clickable {
                        if (checked) selected = selected - file.path
                        else if (selected.size < 20) selected = selected + file.path
                    }) {
                        preview?.let { Image(it, file.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                            ?: Text(file.name)
                        Checkbox(checked, onCheckedChange = null, modifier = Modifier.padding(4.dp))
                    }
                }
            }
            Button(onClick = { attach(selected) }, enabled = selected.isNotEmpty() && !busy,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Text("Adicionar (${selected.size})")
            }
        }
    }
}
