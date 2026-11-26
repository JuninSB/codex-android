package local.codex.mobile.core

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.Path
import android.os.Build
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

class DeviceControlService : AccessibilityService() {
    companion object {
        @Volatile private var instance: DeviceControlService? = null
        val connected get() = instance != null
        internal fun setOverlay(active: Boolean, message: String? = null) {
            instance?.let { service -> android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (active) service.showIndicator(message) else service.hideIndicator()
            } }
        }
        internal suspend fun execute(command: String): JSONObject {
            val service = instance ?: error("Ative o serviço de acessibilidade Controle do Codex Mobile.")
            return service.perform(JSONObject(command))
        }
    }
    private var indicator: DeviceControlIndicator? = null
    private var customIndicatorText = false
    private var gestureActive = false
    private val touchScope = kotlinx.coroutines.CoroutineScope(Dispatchers.Main)
    private data class HeldTouch(
        val release: CompletableDeferred<Unit> = CompletableDeferred(),
        val finished: CompletableDeferred<JSONObject> = CompletableDeferred()
    )
    private var heldTouch: HeldTouch? = null
    private var indicatorManager: android.view.WindowManager? = null

    override fun onServiceConnected() { instance = this }
    override fun onInterrupt() = Unit
    override fun onUnbind(intent: Intent?): Boolean { hideIndicator(); instance = null; DeviceControlSession.stop(this); return super.onUnbind(intent) }
    override fun onDestroy() { hideIndicator(); instance = null; DeviceControlSession.stop(this); super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    private fun showIndicator(message: String?) {
        var view = indicator
        if (view == null) {
            view = DeviceControlIndicator(this)
            val manager = getSystemService(android.view.WindowManager::class.java)
            val params = android.view.WindowManager.LayoutParams(
                android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT,
                android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT
            ).apply {
                gravity = android.view.Gravity.TOP or android.view.Gravity.START
                if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            try { manager.addView(view, params) } catch (_: Exception) { return }
            indicator = view
            indicatorManager = manager
        }
        if (message != null) view.updateMessage(message)
    }

    private fun hideIndicator() {
        heldTouch?.release?.complete(Unit)
        indicator?.let { view -> runCatching { indicatorManager?.removeViewImmediate(view) } }
        indicator = null
        indicatorManager = null
        customIndicatorText = false
    }

    private suspend fun perform(action: JSONObject): JSONObject = withContext<JSONObject>(Dispatchers.Main) {
        val actionName = action.getString("action")
        if (!customIndicatorText) showIndicator(when (actionName) {
            "screenshot" -> "Verificando a tela…"
            "tap" -> "Tocando na tela…"
            "long_press" -> "Segurando na tela…"
            "swipe" -> "Deslizando na tela…"
            "back" -> "Voltando…"
            "home" -> "Abrindo a tela inicial…"
            "open_app" -> "Abrindo aplicativo…"
            else -> null
        })
        when (actionName) {
            "press" -> press(action)
            "release" -> {
                val touch = heldTouch ?: error("Não há toque para soltar.")
                touch.release.complete(Unit)
                touch.finished.await()
            }
            "sequence" -> {
                val session = checkNotNull(DeviceControlSession.chat)
                val steps = action.getJSONArray("steps")
                require(steps.length() in 1..6)
                val allowed = setOf("multitouch", "screenshot", "watch_region", "wait", "tap", "swipe", "long_press")
                val plan = List(steps.length()) { steps.getJSONObject(it) }
                require(plan.all { it.optString("action") in allowed })
                val images = org.json.JSONArray()
                val messages = mutableListOf<String>()
                var failed = false
                withTimeout(30000) {
                    for ((index, step) in plan.withIndex()) {
                        check(DeviceControlSession.chat == session)
                        if (step.optString("action") in setOf("screenshot", "watch_region")) {
                            step.remove("outputWidth")
                            step.remove("outputHeight")
                            step.put("maxEdge", step.optInt("maxEdge", 720).coerceIn(1, 720))
                            step.put("sequenceFrame", true)
                        }
                        val result = perform(step)
                        messages.add("Etapa ${index + 1}: " + result.optString("stdout", result.optString("error")))
                        result.optJSONArray("images")?.let { frames ->
                            for (i in 0 until frames.length()) if (images.length() < 3) images.put(frames.getString(i))
                        }
                        if (result.has("image") && images.length() < 3) images.put(result.getString("image"))
                        if (result.optInt("exit", 1) != 0) { failed = true; break }
                    }
                }
                obj("exit" to if (failed) 1 else 0, "stdout" to messages.joinToString("\n"), "images" to images)
            }
            "wait" -> {
                kotlinx.coroutines.delay(action.getLong("delayMs").also { require(it in 0..5000) })
                obj("exit" to 0, "stdout" to "Espera concluída.")
            }
            "screenshot", "watch_region" -> {
                val session = checkNotNull(DeviceControlSession.chat)
                fun authorized() = check(DeviceControlSession.chat == session && instance === this@DeviceControlService)
                val threshold = action.optInt("changedPixels", 1)
                val watching = actionName == "watch_region"
                var baseline: IntArray? = null
                val deadline = android.os.SystemClock.elapsedRealtime() + action.optLong("timeoutMs", 30000).coerceIn(1000, 90000)
                if (watching) {
                    require(action.has("width") && action.has("height"))
                    val overlay = indicator
                    val x = action.optInt("x").toFloat()
                    val y = action.optInt("y").toFloat()
                    overlay?.region = android.graphics.RectF(x, y, x + action.getInt("width"), y + action.getInt("height"))
                    try {
                    do {
                        authorized()
                        val pixels = mutableListOf<IntArray>()
                        screenshot(action, pixels)
                        val current = pixels.single()
                        val first = baseline
                        require(threshold in 1..current.size)
                        if (first == null) baseline = current
                        else if (current.indices.count { current[it] != first[it] } >= threshold) break
                        kotlinx.coroutines.delay(750)
                        check(android.os.SystemClock.elapsedRealtime() < deadline) { "Tempo de observação esgotado." }
                    } while (true)
                    } finally {
                        overlay?.region = null
                    }
                    if (!action.optBoolean("capture")) return@withContext obj("exit" to 0, "stdout" to "A região mudou. Continue com a ação solicitada.")
                    kotlinx.coroutines.delay(750)
                }
                kotlinx.coroutines.delay(action.optLong("delayMs").coerceIn(0, 20000))
                authorized()
                screenshot(action, byteLimit = if (action.optBoolean("sequenceFrame")) 400_000 else 1_350_000)
            }
            "insert_text" -> {
                val node = findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_INPUT)
                    ?: error("Toque primeiro no campo de texto.")
                check(node.isEditable && !node.isPassword) { "Campo incompatível com inserção de texto." }
                val previous = node.text?.toString().orEmpty()
                val start = node.textSelectionStart.takeIf { it in 0..previous.length } ?: previous.length
                val end = node.textSelectionEnd.takeIf { it in 0..previous.length } ?: start
                val value = previous.replaceRange(minOf(start,end), maxOf(start,end), action.getString("text"))
                val args = android.os.Bundle().apply { putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
                check(node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, args)) { "O campo recusou o texto." }
                obj("exit" to 0, "stdout" to "Texto inserido.")
            }
            "speak" -> {
                val message = action.optString("message").trim()
                require(message.isNotEmpty() && message.length <= 120 && message.none { it.isISOControl() }) { "Informe uma mensagem curta para o indicador." }
                showIndicator(message)
                customIndicatorText = true
                obj("exit" to 0, "stdout" to "Mensagem exibida no indicador.")
            }
            "tap", "long_press", "swipe", "multitouch" -> {
                check(!gestureActive) { "Outro gesto está ativo. Combine os dedos em multitouch." }
                val session = checkNotNull(DeviceControlSession.chat)
                val metrics = resources.displayMetrics
                fun coordinate(name: String, max: Int): Float {
                    require(action.has(name)) { "Coordenada $name ausente." }
                    val v = action.getInt(name)
                    require(v in 0 until max) { "Coordenada $name fora da tela." }
                    return v.toFloat()
                }
                if (actionName == "multitouch") return@withContext multitouch(action, session)
                val x = coordinate("x", metrics.widthPixels); val y = coordinate("y", metrics.heightPixels)
                val kind = action.getString("action")
                val endX = if (kind == "swipe") coordinate("x2", metrics.widthPixels) else x
                val endY = if (kind == "swipe") coordinate("y2", metrics.heightPixels) else y
                val path = Path().apply {
                    moveTo(x, y)
                    if (kind == "swipe") lineTo(endX, endY)
                }
                val duration = when (kind) { "tap" -> 80L; "long_press" -> action.optLong("duration", 800L).coerceIn(500L, 3000L); else -> action.optLong("duration", 400L).coerceIn(100L, 3000L) }
                val done = CompletableDeferred<Boolean>()
                val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, duration)).build()
                val overlay = indicator
                gestureActive = true
                val started = android.os.SystemClock.uptimeMillis()
                var elapsed: Long
                overlay?.gesture = floatArrayOf(x, y, endX, endY, if (kind == "long_press") 1f else 0f)
                try {
                check(dispatchGesture(gesture, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) { done.complete(true) }
                    override fun onCancelled(gestureDescription: GestureDescription?) { done.complete(false) }
                }, null)) { "O Android recusou o gesto." }
                check(withTimeout(5000) { done.await() }) { "O gesto foi cancelado." }
                elapsed = android.os.SystemClock.uptimeMillis() - started
                kotlinx.coroutines.delay(650)
                } finally {
                    gestureActive = false
                    overlay?.gesture = null
                }
                obj("exit" to 0, "stdout" to "Gesto concluído. Programado: ${duration} ms. Até a confirmação do Android: ${elapsed} ms.")
            }
            "back", "home" -> {
                val flag = if (action.getString("action") == "back") GLOBAL_ACTION_BACK else GLOBAL_ACTION_HOME
                check(performGlobalAction(flag)) { "O Android recusou a ação." }
                obj("exit" to 0, "stdout" to "Ação concluída.")
            }
            "open_app" -> {
                val packageName = action.getString("package")
                require(packageName.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))) { "Nome de pacote inválido." }
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    startActivity(intent)
                } catch (_: android.content.ActivityNotFoundException) {
                    error("A abertura nativa de $packageName não encontrou uma atividade. " +
                        "Se o Shizuku estiver conectado, use adb_shell para resolver a atividade de launcher desse pacote " +
                        "e abra o componente encontrado com am start -n.")
                } catch (_: SecurityException) {
                    error("O Android recusou a abertura nativa de $packageName. " +
                        "Se o Shizuku estiver conectado, use adb_shell para verificar a atividade de launcher exportada " +
                        "e tente abrir o componente encontrado com am start -n.")
                }
                obj("exit" to 0, "stdout" to "Solicitada abertura de $packageName.")
            }
            else -> error("Ação desconhecida.")
        }
    }

    private fun press(action: JSONObject): JSONObject {
        check(!gestureActive) { "Outro gesto está ativo." }
        val session = checkNotNull(DeviceControlSession.chat)
        val x = action.getInt("x")
        val y = action.getInt("y")
        val display = getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val size = android.graphics.Point().also { display.getRealSize(it) }
        require(x in 0 until size.x && y in 0 until size.y) { "Coordenadas fora da tela." }
        val duration = action.optLong("duration", 8000)
        require(duration in 250..15000)
        val touch = HeldTouch()
        heldTouch = touch
        gestureActive = true
        val overlay = indicator
        overlay?.gesture = floatArrayOf(x.toFloat(), y.toFloat(), x.toFloat(), y.toFloat(), 1f)
        touchScope.launch {
            val started = android.os.SystemClock.uptimeMillis()
            try {
                var previous: GestureDescription.StrokeDescription? = null
                do {
                    val remaining = duration - (android.os.SystemClock.uptimeMillis() - started)
                    val release = remaining <= 0 || touch.release.isCompleted ||
                        DeviceControlSession.chat != session || instance !== this@DeviceControlService
                    if (previous == null && release) break
                    val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
                    val segment = if (release) 1L else remaining.coerceIn(1, 250)
                    val stroke = previous?.continueStroke(path, 0, segment, !release)
                        ?: GestureDescription.StrokeDescription(path, 0, segment, !release)
                    val completed = CompletableDeferred<Boolean>()
                    check(dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) { completed.complete(true) }
                        override fun onCancelled(gestureDescription: GestureDescription?) { completed.complete(false) }
                    }, null)) { "O Android recusou a etapa do toque." }
                    check(withTimeout(3000) { completed.await() }) { "O Android cancelou o toque." }
                    previous = stroke
                } while (!release)
                touch.finished.complete(obj("exit" to 0, "stdout" to
                    "Toque encerrado após ${android.os.SystemClock.uptimeMillis() - started} ms. Limite programado: $duration ms."))
            } catch (error: Exception) {
                touch.finished.complete(obj("error" to (error.message ?: "Falha no toque.")))
            } finally {
                gestureActive = false
                overlay?.gesture = null
            }
        }
        return obj("exit" to 0, "stdout" to "Toque solicitado. Use screenshot para observar e release para soltar. Limite: $duration ms.")
    }

    private suspend fun multitouch(action: JSONObject, session: String): JSONObject = coroutineScope {
        val strokes = action.getJSONArray("strokes")
        require(strokes.length() in 1..5) { "Informe de 1 a 5 dedos." }
        val display = getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val size = android.graphics.Point().also { display.getRealSize(it) }
        val builder = GestureDescription.Builder()
        var total = 0L
        for (index in 0 until strokes.length()) {
            val finger = strokes.getJSONObject(index)
            val x = finger.getInt("x")
            val y = finger.getInt("y")
            val endX = finger.optInt("x2", x)
            val endY = finger.optInt("y2", y)
            val start = finger.optLong("startMs")
            val duration = finger.getLong("duration")
            require(x in 0 until size.x && endX in 0 until size.x && y in 0 until size.y && endY in 0 until size.y)
            require(start in 0..9000 && duration in 1..10000 && start + duration <= 10000)
            val path = Path().apply {
                moveTo(x.toFloat(), y.toFloat())
                if (x != endX || y != endY) lineTo(endX.toFloat(), endY.toFloat())
            }
            builder.addStroke(GestureDescription.StrokeDescription(path, start, duration))
            total = maxOf(total, start + duration)
        }
        val offsets = action.optJSONArray("frameAtMs")
        require((offsets?.length() ?: 0) <= 3)
        val times = List(offsets?.length() ?: 0) { offsets!!.getLong(it) }
        require(times.all { it in 0..total } && times.zipWithNext().all { (a, b) -> b - a >= 750 })
        gestureActive = true
        try {
            val done = CompletableDeferred<Long?>()
            val started = android.os.SystemClock.uptimeMillis()
            check(dispatchGesture(builder.build(), object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    done.complete(android.os.SystemClock.uptimeMillis() - started)
                }
                override fun onCancelled(gestureDescription: GestureDescription?) { done.complete(null) }
            }, null)) { "O Android recusou o multitoque." }
            val frames = async {
                times.map { offset ->
                    kotlinx.coroutines.delay((started + offset - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0))
                    check(DeviceControlSession.chat == session) { "Sessão de controle encerrada." }
                    screenshot(JSONObject().put("maxEdge", action.optInt("maxEdge", 720).coerceIn(1, 720)), byteLimit = 400_000)
                }
            }
            val elapsed = withTimeout(total + 3000) { done.await() } ?: error("O Android cancelou o multitoque.")
            val results = frames.await()
            obj("exit" to 0, "stdout" to ("Multitoque programado: ${total} ms. Confirmação do Android: ${elapsed} ms. " +
                results.joinToString(" | ") { it.optString("stdout", it.optString("error")) }),
                "images" to org.json.JSONArray(results.mapNotNull { it.optString("image").takeIf(String::isNotEmpty) }))
        } finally {
            gestureActive = false
        }
    }

    private suspend fun screenshot(action: JSONObject, samples: MutableList<IntArray>? = null, byteLimit: Int = 1_350_000): JSONObject {
        check(Build.VERSION.SDK_INT >= 30) { "Captura pela acessibilidade requer Android 11 ou superior." }
        val done = CompletableDeferred<JSONObject>()
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                try {
                    val buffer = result.hardwareBuffer
                    val hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace ?: ColorSpace.get(ColorSpace.Named.SRGB))
                        ?: error("O Android não retornou uma imagem.")
                    val full = hardware.copy(Bitmap.Config.ARGB_8888, false)
                    val screenWidth = full.width
                    val screenHeight = full.height
                    buffer.close()
                    hardware.recycle()
                    val x = action.optInt("x")
                    val y = action.optInt("y")
                    val w = action.optInt("width", full.width - x)
                    val h = action.optInt("height", full.height - y)
                    require(x >= 0 && y >= 0 && w in 1..(full.width-x) && h in 1..(full.height-y)) { "Região fora da tela." }
                    if (samples != null) {
                        val pixels = IntArray(w*h)
                        full.getPixels(pixels,0,w,x,y,w,h)
                        full.recycle()
                        samples.add(pixels)
                        done.complete(obj("exit" to 0))
                        return
                    }
                    val crop = Bitmap.createBitmap(full,x,y,w,h)
                    if (crop !== full) full.recycle()
                    val maxEdge = action.optInt("maxEdge", maxOf(w, h)).coerceAtLeast(1)
                    val scale = minOf(1.0, maxEdge.toDouble() / maxOf(w, h))
                    val ow = action.optInt("outputWidth", (w * scale).toInt().coerceAtLeast(1))
                    val oh = action.optInt("outputHeight", (h * scale).toInt().coerceAtLeast(1))
                    require(ow in 1..w && oh in 1..h)
                    val bitmap = Bitmap.createScaledBitmap(crop,ow,oh,true)
                    if (bitmap !== crop) crop.recycle()
                    val out = ByteArrayOutputStream()
                    for (quality in listOf(65, 50, 35)) {
                        out.reset()
                        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out))
                        if (out.size() <= byteLimit) break
                    }
                    bitmap.recycle()
                    val bytes = out.toByteArray()
                    require(bytes.size <= byteLimit) { "A captura excedeu o tamanho permitido." }
                    val orientation = if (screenWidth > screenHeight) "paisagem" else "retrato"
                    done.complete(obj("exit" to 0, "stdout" to "Tela ${screenWidth}x$screenHeight ($orientation). Origem ($x,$y), região ${w}x$h, imagem ${ow}x$oh.",
                        "image" to ("data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP))))
                } catch (e: Exception) { done.complete(obj("error" to (e.message ?: "Falha na captura."))) }
            }
            override fun onFailure(errorCode: Int) { done.complete(obj("error" to "Falha ao capturar a tela (código $errorCode).")) }
        })
        return withTimeout(10000) { done.await() }
    }
}
