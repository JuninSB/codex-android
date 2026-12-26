package local.codex.mobile.core

import local.codex.mobile.BuildConfig

import android.content.Context
import android.net.ConnectivityManager
import android.os.Environment
import android.os.SystemClock
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.net.ServerSocket
import java.security.SecureRandom
import java.util.zip.GZIPInputStream

internal data class StartupProgress(
    val title: String,
    val line: String,
    val fraction: Float? = null,
    val entries: Int? = null
)

internal class UbuntuRuntime private constructor(private val context: Context) {
    private val root = File(context.filesDir, "ubuntu")
    private val mutex = Mutex()
    private var process: Process? = null
    private var client: CodexClient? = null
    private var hasStorage = false
    private val output = ArrayDeque<String>()

    private val repairBackup get() = File(context.filesDir, "ubuntu-antes-do-reparo")
    private val repairStaging get() = File(context.filesDir, "ubuntu-reparo-preparando")

    private fun recoverInterruptedRepair() {
        if (!root.exists() && repairBackup.exists()) {
            check(repairBackup.renameTo(root)) { "Não foi possível recuperar o Ubuntu anterior." }
        }
    }

    suspend fun repair(progress: (StartupProgress) -> Unit) = mutex.withLock {
        withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
            recoverInterruptedRepair()
            check(root.isDirectory) { "O Ubuntu instalado não foi encontrado." }
            process?.let { previous ->
                previous.destroy()
                if (!previous.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    previous.destroyForcibly()
                    check(previous.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) { "Não foi possível parar o Ubuntu." }
                }
            }
            process = null
            client = null
            if (repairStaging.exists()) removeStaging(repairStaging)
            check(repairStaging.mkdir()) { "Não foi possível preparar o novo Ubuntu." }
            try {
                unpack("ubuntu.tgz", repairStaging, "Reparando Ubuntu · 1/2", progress)
                unpack("tools.tgz", repairStaging, "Reparando Codex e Node.js · 2/2", progress)
                progress(StartupProgress("Preservando seus dados…", "Copiando home, histórico e links."))
                for (name in listOf("root", "home", ".l2s")) {
                    val source = File(root, name)
                    val target = File(repairStaging, name)
                    if (!java.nio.file.Files.exists(source.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue
                    if (target.exists() || java.nio.file.Files.isSymbolicLink(target.toPath())) removeStaging(target)
                    copyPreserved(source, target)
                }
                listOf("root/Projetos", "sdcard", "storage", "opt/codex-mobile").forEach { File(repairStaging, it).mkdirs() }
                writeToolsVersion(repairStaging)
                check(File(repairStaging, ".codex-mobile-runtime-v1").createNewFile())
                if (repairBackup.exists()) {
                    val archive = File(context.filesDir, "ubuntu-antes-do-reparo-" + java.util.UUID.randomUUID())
                    check(repairBackup.renameTo(archive)) { "Não foi possível preservar o backup anterior." }
                }
                check(root.renameTo(repairBackup)) { "Não foi possível guardar o Ubuntu anterior." }
                if (!repairStaging.renameTo(root)) {
                    check(repairBackup.renameTo(root)) { "O Ubuntu anterior permanece em ubuntu-antes-do-reparo." }
                    error("Não foi possível ativar o Ubuntu reparado; o anterior foi restaurado.")
                }
            } catch (error: Exception) {
                recoverInterruptedRepair()
                throw error
            }
        }
    }

    private fun copyPreserved(source: File, destination: File) {
        val sourcePath = source.toPath()
        val targetPath = destination.toPath()
        java.nio.file.Files.walkFileTree(sourcePath, object : java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
            override fun preVisitDirectory(dir: java.nio.file.Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                java.nio.file.Files.createDirectories(targetPath.resolve(sourcePath.relativize(dir)))
                return java.nio.file.FileVisitResult.CONTINUE
            }
            override fun visitFile(file: java.nio.file.Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                val dest = targetPath.resolve(sourcePath.relativize(file))
                java.nio.file.Files.copy(file, dest, java.nio.file.LinkOption.NOFOLLOW_LINKS, java.nio.file.StandardCopyOption.COPY_ATTRIBUTES)
                return java.nio.file.FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir: java.nio.file.Path, exc: java.io.IOException?): java.nio.file.FileVisitResult {
                if (exc != null) throw exc
                val dest = targetPath.resolve(sourcePath.relativize(dir))
                Os.chmod(dest.toString(), Os.stat(dir.toString()).st_mode and 511)
                return java.nio.file.FileVisitResult.CONTINUE
            }
        })
    }

    private val contextModeRoot get() = File(root, "opt/codex-mobile/context-mode")
    private val contextModeFlag get() = File(root, "root/.codex/.mobile-context-mode")
    val contextModeEnabled: Boolean get() = contextModeFlag.isFile

    suspend fun setContextMode(enabled: Boolean, progress: (StartupProgress) -> Unit): CodexClient =
        launchRuntime(progress, enabled)

    suspend fun start(progress: (StartupProgress) -> Unit): CodexClient = launchRuntime(progress, null)

    private suspend fun launchRuntime(progress: (StartupProgress) -> Unit, change: Boolean?): CodexClient = mutex.withLock {
        withContext(Dispatchers.IO) {
            val shared = Environment.isExternalStorageManager()
            if (change == null && process?.isAlive == true && client?.ready() == true && hasStorage == shared) {
                return@withContext checkNotNull(client)
            }
            process?.let { previous ->
                previous.destroy()
                if (!previous.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) {
                    previous.destroyForcibly()
                    check(previous.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) {
                        "O serviço anterior do Ubuntu ainda está ativo."
                    }
                }
            }
            client = null
            hasStorage = shared
            progress(StartupProgress("Preparando Ubuntu…", "Verificando o ambiente local."))
            install(progress)
            if (change != null || contextModeEnabled) installContextMode(progress)
            val native = File(context.applicationInfo.nativeLibraryDir)
            val token = ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") {
                "%02x".format(it.toInt() and 255)
            }
            val port = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { it.localPort }
            val sharedDir = Environment.getExternalStorageDirectory()
            if (shared) runCatching {
                val appFolder = File(sharedDir, "codex-android")
                appFolder.mkdirs()
                File(appFolder, ".nomedia").createNewFile()
            }
            val workspace = if (shared) "/sdcard/codex-android/arquivos do chat" else "/root/Projetos"
            val dns = File(context.filesDir, "ubuntu-resolv.conf")
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            val addresses = connectivity?.getLinkProperties(connectivity.activeNetwork)?.dnsServers.orEmpty()
            dns.writeText(addresses.mapNotNull { it.hostAddress?.substringBefore('%') }
                .ifEmpty { listOf("1.1.1.1", "8.8.8.8") }.joinToString("\n", postfix = "\n") { "nameserver $it" })
            val tmp = File(context.cacheDir, "proot").apply { mkdirs() }
            // Backing files must survive process restarts and cache cleanup.
            val links = File(root, ".l2s")
            check(links.isDirectory || links.mkdirs()) { "Não foi possível preparar os links do Ubuntu." }
            val launch = mutableListOf(
                File(native, "libproot.so").path, "--kill-on-exit", "--link2symlink", "-0", "-r", root.path,
                "-b", "/dev", "-b", "/proc", "-b", "/sys",
                "-b", "${dns.path}:/etc/resolv.conf", "-w", "/opt/codex-mobile"
            )
            if (shared) {
                launch += listOf("-b", "${sharedDir.path}:/sdcard")
                if (File("/storage").isDirectory) launch += listOf("-b", "/storage:/storage")
            }
            launch += listOf(
                "/usr/bin/env", "-i",
                "HOME=/root", "USER=root", "LOGNAME=root", "SHELL=/bin/bash", "TERM=xterm-256color",
                "LANG=C.UTF-8", "TMPDIR=/tmp", "PATH=/opt/node/bin:/opt/codex/bin:/opt/codex/codex-path:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            )
            fun builder(command: List<String>) = ProcessBuilder(command).redirectErrorStream(true).apply {
                environment().apply {
                    remove("LD_PRELOAD")
                    put("LD_LIBRARY_PATH", native.path)
                    put("PROOT_LOADER", File(native, "libproot_loader.so").path)
                    put("PROOT_TMP_DIR", tmp.path)
                    put("PROOT_L2S_DIR", links.path)
                    put("PROOT_NO_SECCOMP", "1")
                }
            }
            if (change != null) withContext(kotlinx.coroutines.NonCancellable) {
                progress(StartupProgress("Context Mode", if (change) "Validando MCP, hooks e skills…" else "Restaurando configurações…"))
                // Keep setup backups separate. Upstream --remove undoes ALL runs in this directory.
                val setup = launch + listOf(
                    "CONTEXT_MODE_DATA_DIR=/root/.local/state/codex-mobile/context-mode-setup",
                    "/opt/node/bin/node", "/opt/codex-mobile/context-mode/package/cli.mjs",
                    "setup", "--agents", "codex", "--yes", "--quiet"
                ) + if (change) emptyList() else listOf("--remove")
                val installer = builder(setup).redirectOutput(File("/dev/null")).start()
                installer.outputStream.close()
                if (!installer.waitFor(180, java.util.concurrent.TimeUnit.SECONDS)) {
                    installer.destroyForcibly()
                    installer.waitFor()
                    error("Context Mode excedeu o tempo de validação. Confira a configuração do Codex.")
                }
                check(installer.exitValue() == 0) {
                    "Falha na configuração do Context Mode. Confira o relatório em ~/.local/state/codex-mobile/context-mode-setup."
                }
                if (change) {
                    contextModeFlag.parentFile?.mkdirs()
                    check(contextModeFlag.isFile || contextModeFlag.createNewFile()) {
                        "Não foi possível registrar a ativação do Context Mode."
                    }
                } else {
                    check(!contextModeFlag.exists() || contextModeFlag.delete())
                }
            }
            progress(StartupProgress("Iniciando Codex…", "Abrindo o serviço local no Ubuntu."))
            launch += listOf(
                "CODEX_MOBILE_PORT=$port", "CODEX_MOBILE_TOKEN=$token", "CODEX_MOBILE_WORKSPACE=$workspace",
                "CODEX_MOBILE_INTERNAL_WORKSPACE=/root/Projetos", "CODEX_MOBILE_EMBEDDED=1",
                "CODEX_MOBILE_DEVICE_CONTROL=${if (BuildConfig.DEVICE_CONTROL) 1 else 0}",
                "CODEX_MOBILE_CONTEXT_MODE=${if (contextModeEnabled) 1 else 0}",
                "CODEX_MOBILE_CHATSTORE=/opt/codex-mobile/chatstore",
                "CODEX_MOBILE_RELAY=/opt/codex-mobile/chatstore",
                "/opt/node/bin/node", "/opt/codex-mobile/server.mjs"
            )
            synchronized(output) { output.clear() }
            val child = builder(launch).start()
            process = child
            Thread({
                drainRuntimeOutput(child.inputStream, { child.isAlive }) { line ->
                    synchronized(output) {
                        if (output.size >= 16) output.removeFirst()
                        output.addLast(line.replace(token, "[local]").take(450))
                    }
                }
            }, "codex-runtime-output").apply { isDaemon = true; start() }
            val connection = CodexClient("http://127.0.0.1:$port/$token/")
            repeat(45) {
                if (!child.isAlive) {
                    val detail = synchronized(output) { output.takeLast(3).joinToString("\n") }
                    error("O Ubuntu encerrou durante a inicialização.\n$detail")
                }
                if (connection.ready()) {
                    client = connection
                    return@withContext connection
                }
                delay(350)
            }
            child.destroy()
            error("O Ubuntu iniciou, mas o serviço Codex não respondeu.")
        }
    }

    private fun installContextMode(progress: (StartupProgress) -> Unit) {
        val target = contextModeRoot
        val staging = File(target.parentFile, "context-mode-staging")
        val previous = File(target.parentFile, "context-mode-previous")
        if (!target.exists() && previous.exists()) check(previous.renameTo(target))
        if (listOf("cli.mjs", "server.mjs", "hook.mjs").all { File(target, "package/$it").isFile } &&
            File(target, ".version").takeIf { it.isFile }?.readText() == CONTEXT_MODE_VERSION) return
        if (staging.exists()) removeStaging(staging)
        check(staging.mkdir())
        unpack("context-mode.tgz", staging, "Preparando Context Mode…", progress)
        check(org.json.JSONObject(File(staging, "package/package.json").readText()).getString("version") == CONTEXT_MODE_VERSION) {
            "Versão incompatível do pacote Context Mode."
        }
        File(staging, ".version").writeText(CONTEXT_MODE_VERSION)
        if (previous.exists()) removeStaging(previous)
        if (target.exists()) check(target.renameTo(previous))
        if (!staging.renameTo(target)) {
            if (previous.exists()) check(previous.renameTo(target))
            error("Falha ao ativar o pacote do Context Mode.")
        }
        if (previous.exists()) removeStaging(previous)
    }

    private fun install(progress: (StartupProgress) -> Unit) {
        recoverInterruptedRepair()
        val marker = File(root, ".codex-mobile-runtime-v1")
        if (!marker.exists()) {
            val staging = File(context.filesDir, "ubuntu-instalando")
            if (staging.exists()) removeStaging(staging)
            check(staging.mkdir()) { "Falha ao reservar espaço para o Ubuntu." }
            listOf("ubuntu.tgz", "tools.tgz").forEachIndexed { index, asset ->
                val title = if (index == 0) "Extraindo Ubuntu · 1/2" else "Extraindo Codex e Node.js · 2/2"
                unpack(asset, staging, title, progress)
            }
            progress(StartupProgress("Finalizando instalação…", "Preparando as pastas e o serviço do Codex."))
            File(staging, "root/Projetos").mkdirs()
            listOf("sdcard", "storage", "opt/codex-mobile").forEach { File(staging, it).mkdirs() }
            writeToolsVersion(staging)
            File(staging, marker.name).createNewFile()
            check(staging.renameTo(root)) { "Falha ao concluir a instalação do Ubuntu." }
        }
        updateCodexTools(progress)
        val certificates = File(root, "etc/ssl/certs/ca-certificates.crt")
        if (!certificates.exists()) {
            certificates.parentFile?.mkdirs()
            context.assets.open("ca-certificates.crt").use { source ->
                certificates.outputStream().use { source.copyTo(it) }
            }
        }
        val versionFile = File(root, "opt/codex-mobile/assets-version")
        val apk = File(context.applicationInfo.sourceDir)
        val version = "${apk.path}:${apk.lastModified()}:${apk.length()}"
        val targets = listOf(
            "codex-mobile.rules" to File(root, "root/.codex/rules/codex-mobile.rules"),
            "chatstore.bin" to File(root, "opt/codex-mobile/chatstore"),
            "server.mjs" to File(root, "opt/codex-mobile/server.mjs")
        ) + if (BuildConfig.DEVICE_CONTROL) listOf(
            "skills/android-device-control/SKILL.md" to
                File(root, "root/.codex/skills/android-device-control/SKILL.md")
        ) else emptyList()
        if (versionFile.isFile && versionFile.readText() == version &&
            targets.all { (asset, file) -> file.length() > 0 && (asset != "chatstore.bin" || file.canExecute()) }) return
        for ((asset, destination) in targets) {
            destination.parentFile?.mkdirs()
            val temp = File(destination.parentFile, destination.name + ".new")
            context.assets.open(asset).use { src -> temp.outputStream().use { src.copyTo(it) } }
            if (asset == "chatstore.bin") check(temp.setExecutable(true, true))
            check(temp.renameTo(destination)) { "Não foi possível atualizar $asset no Ubuntu." }
        }
        versionFile.writeText(version)
    }

    private fun writeToolsVersion(destination: File) {
        val marker = File(destination, "opt/codex-mobile/tools-version")
        marker.parentFile?.mkdirs()
        marker.writeText(BuildConfig.CODEX_RUNTIME_VERSION)
    }

    private fun updateCodexTools(progress: (StartupProgress) -> Unit) {
        val marker = File(root, "opt/codex-mobile/tools-version")
        val installed = File(root, "opt/codex")
        val backup = File(root, "opt/codex-atualizacao-anterior")
        if (!installed.exists() && backup.exists()) {
            check(backup.renameTo(installed)) { "Não foi possível restaurar o Codex anterior." }
        }
        if (marker.isFile && marker.readText() == BuildConfig.CODEX_RUNTIME_VERSION &&
            File(installed, "bin/codex").canExecute()) {
            if (backup.exists()) removeStaging(backup)
            return
        }
        val staging = File(context.filesDir, "codex-atualizando")
        if (staging.exists()) removeStaging(staging)
        check(staging.mkdir()) { "Não foi possível preparar a atualização do Codex." }
        unpack("tools.tgz", staging, "Atualizando Codex…", progress)
        val replacement = File(staging, "opt/codex")
        check(File(replacement, "bin/codex").canExecute()) { "O pacote do Codex não contém o executável." }
        if (backup.exists()) removeStaging(backup)
        if (installed.exists()) check(installed.renameTo(backup)) { "Não foi possível guardar o Codex anterior." }
        if (!replacement.renameTo(installed)) {
            if (backup.exists()) check(backup.renameTo(installed)) { "Não foi possível restaurar o Codex anterior." }
            error("Não foi possível ativar a atualização do Codex.")
        }
        writeToolsVersion(root)
        if (backup.exists()) removeStaging(backup)
        removeStaging(staging)
    }

    private fun removeStaging(dir: File) {
        if (!java.nio.file.Files.isSymbolicLink(dir.toPath()) && dir.isDirectory) {
            dir.listFiles()?.forEach(::removeStaging)
        }
        check(dir.delete()) { "Falha ao limpar uma extração incompleta." }
    }

    private fun unpack(asset: String, staging: File, title: String, progress: (StartupProgress) -> Unit) {
        val length = runCatching { context.assets.openFd(asset).use { it.length } }.getOrNull()
            ?.takeIf { it > 0 }
        var extracted = 0
        var lastUpdate = Long.MIN_VALUE
        var current = "Abrindo $asset…"
        fun report(bytes: Long, force: Boolean = false) {
            val time = SystemClock.elapsedRealtime()
            if (!force && lastUpdate != Long.MIN_VALUE && time - lastUpdate < 180) return
            lastUpdate = time
            progress(StartupProgress(title, current,
                length?.let { (bytes.toDouble() / it).coerceIn(0.0, 1.0).toFloat() }, extracted))
        }
        report(0, force = true)
        val hardLinks = mutableListOf<Pair<File, File>>()
        val modes = mutableListOf<Pair<File, Int>>()
        val rootPath = staging.canonicalFile.toPath()
        fun entryFile(name: String): File {
            val target = rootPath.resolve(name.removePrefix("./")).normalize()
            require(target.startsWith(rootPath) && target.toFile().parentFile?.canonicalFile?.toPath()?.startsWith(rootPath) == true) {
                "Caminho inválido no pacote do Ubuntu."
            }
            return target.toFile()
        }
        context.assets.open(asset).buffered().use { source ->
            val compressed = ArchiveInput(source)
            TarArchiveInputStream(GZIPInputStream(compressed, 32 * 1024)).use { tar ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val entry = tar.nextEntry ?: break
                    if (entry.name == "." || entry.name == "./") continue
                    current = entry.name
                    report(compressed.bytes)
                    val target = entryFile(entry.name)
                    target.parentFile?.mkdirs()
                    when {
                        entry.isDirectory -> {
                            target.mkdirs()
                            modes += target to (entry.mode and 511)
                        }
                        entry.isSymbolicLink -> Os.symlink(entry.linkName, target.path)
                        entry.isLink -> hardLinks += target to entryFile(entry.linkName.removePrefix("/"))
                        entry.isFile -> {
                            target.outputStream().use { stream ->
                                while (true) {
                                    val count = tar.read(buffer)
                                    if (count <= 0) break
                                    stream.write(buffer, 0, count)
                                    report(compressed.bytes)
                                }
                            }
                            Os.chmod(target.path, entry.mode and 511 or 384)
                        }
                    }
                    extracted++
                }
            }
            current = "Conferindo arquivos e permissões…"
            report(compressed.bytes, force = true)
        }
        // Android can reject hard links in private app storage. Archive aliases
        // need the same bytes and permissions, so extract independent copies.
        for ((target, source) in hardLinks) {
            check(source.isFile && !java.nio.file.Files.isSymbolicLink(source.toPath())) {
                "Arquivo ausente no pacote do Ubuntu: ${source.name}."
            }
            source.copyTo(target)
            Os.chmod(target.path, Os.stat(source.path).st_mode and 511)
        }
        for ((target, mode) in modes.asReversed()) Os.chmod(target.path, mode or 448)
        current = "$asset extraído."
        report(length ?: 0L, force = true)
    }

    private class ArchiveInput(source: InputStream) : FilterInputStream(source) {
        var bytes = 0L
            private set

        override fun read(): Int = super.read().also { if (it >= 0) bytes++ }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            super.read(buffer, offset, length).also { if (it > 0) bytes += it }
    }

    companion object {
        private const val CONTEXT_MODE_VERSION = "2.2.25"
        @Volatile private var instance: UbuntuRuntime? = null
        fun get(context: Context): UbuntuRuntime = instance ?: synchronized(this) {
            instance ?: UbuntuRuntime(context.applicationContext).also { instance = it }
        }
    }
}
