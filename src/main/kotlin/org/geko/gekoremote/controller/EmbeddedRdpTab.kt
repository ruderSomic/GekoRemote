package org.geko.gekoremote.controller

import atlantafx.base.theme.Styles
import javafx.application.Platform
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.Tab
import javafx.scene.layout.BorderPane
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.Region
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.service.EmbeddedRdpTarget
import org.geko.gekoremote.service.RdpFileService
import org.geko.gekoremote.service.RdpHostManager
import org.geko.gekoremote.util.ClientBounds
import org.geko.gekoremote.util.Win32WindowHelper
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64

/**
 * Contenido de pestaña JavaFX que aloja una sesión RDP embebida mediante `GekoRdpHost.exe`.
 */
class EmbeddedRdpTab(
    val connection: Connection,
    private val target: EmbeddedRdpTarget,
    private val rdpHostManager: RdpHostManager,
    private val onStatusMessage: (String) -> Unit,
    private val onOpenExternal: (Connection) -> Unit,
    private val onClosed: (EmbeddedRdpTab) -> Unit
) {
    val tab: Tab = Tab(connection.nombre).apply {
        isClosable = true
    }

    private val statusBadge = Label("Iniciando...").apply {
        styleClass.add("badge-pill")
    }
    private val endpointLabel = Label("${target.server}:${target.port}").apply {
        styleClass.addAll(Styles.TEXT_SMALL, Styles.TEXT_MUTED)
    }
    private val placeholderLabel = Label("Conectando escritorio remoto de ${connection.nombre}...").apply {
        styleClass.add(Styles.TEXT_MUTED)
    }
    private val hostPane = StackPane(placeholderLabel).apply {
        style = "-fx-background-color: #0F172A;"
        minWidth = 200.0
        minHeight = 160.0
    }

    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var stageHwnd: Long? = null
    private var lastBounds: ClientBounds? = null
    private var disposed = false

    init {
        val reconnectBtn = Button("Reconectar").apply {
            styleClass.add(Styles.BUTTON_OUTLINED)
            setOnAction { sendCommand("RECONNECT") }
        }
        val screenshotBtn = Button("Capturar").apply {
            styleClass.add(Styles.BUTTON_OUTLINED)
            setOnAction { captureScreenshot() }
        }
        val externalBtn = Button("Ventana externa").apply {
            styleClass.add(Styles.FLAT)
            setOnAction {
                dispose()
                onOpenExternal(connection)
            }
        }

        val spacer = Region()
        HBox.setHgrow(spacer, Priority.ALWAYS)

        val toolbar = HBox(10.0).apply {
            alignment = Pos.CENTER_LEFT
            padding = Insets(8.0, 12.0, 8.0, 12.0)
            styleClass.add("top-bar")
            children.addAll(
                Label(connection.nombre).apply { styleClass.add(Styles.TITLE_4) },
                endpointLabel,
                statusBadge,
                spacer,
                reconnectBtn,
                screenshotBtn,
                externalBtn
            )
        }

        val root = BorderPane().apply {
            top = toolbar
            center = hostPane
        }

        tab.content = root
        tab.setOnClosed { dispose() }

        tab.selectedProperty().addListener { _, _, isSelected ->
            sendCommand("VISIBLE ${if (isSelected) 1 else 0}")
            if (isSelected) {
                Platform.runLater { syncBounds() }
            }
        }

        hostPane.layoutBoundsProperty().addListener { _, _, _ -> syncBounds() }
        hostPane.localToSceneTransformProperty().addListener { _, _, _ -> syncBounds() }
    }

    fun start(stage: Stage) {
        val hwnd = Win32WindowHelper.findStageHwnd(stage)
        if (hwnd == null) {
            placeholderLabel.text = "No se pudo obtener el identificador de ventana Win32."
            statusBadge.text = "Error"
            return
        }
        this.stageHwnd = hwnd

        // Sincronizar posición si se mueve o redimensiona la ventana principal
        stage.widthProperty().addListener { _, _, _ -> syncBounds() }
        stage.heightProperty().addListener { _, _, _ -> syncBounds() }

        Platform.runLater {
            launchNativeHost(hwnd)
        }
    }

    private fun launchNativeHost(hwnd: Long) {
        if (disposed) return
        val exePath = try {
            rdpHostManager.ensureHostExecutable()
        } catch (ex: Exception) {
            placeholderLabel.text = "No se pudo preparar GekoRdpHost: ${ex.message}"
            statusBadge.text = "Error"
            return
        }

        val bounds = Win32WindowHelper.computeClientBounds(hostPane, hwnd)
            ?: ClientBounds(0, 80, 900, 600)
        lastBounds = bounds

        try {
            val proc = ProcessBuilder(exePath.toAbsolutePath().toString())
                .redirectErrorStream(true)
                .start()
            this.process = proc
            this.writer = BufferedWriter(OutputStreamWriter(proc.outputStream, StandardCharsets.UTF_8))

            startOutputReader(proc)

            val passB64 = Base64.getEncoder().encodeToString(target.password.toByteArray(StandardCharsets.UTF_8))
            sendLine("SERVER=${target.server}")
            sendLine("PORT=${target.port}")
            if (target.username.isNotBlank()) {
                sendLine("USER=${target.username}")
            }
            if (passB64.isNotBlank()) {
                sendLine("PASSWORD_B64=$passB64")
            }
            sendLine("PARENT=$hwnd")
            sendLine("BOUNDS=${bounds.x} ${bounds.y} ${bounds.width} ${bounds.height}")
            sendLine("CONNECT")
        } catch (ex: Exception) {
            placeholderLabel.text = "Error al iniciar host RDP: ${ex.message}"
            statusBadge.text = "Error"
        }
    }

    private fun startOutputReader(proc: Process) {
        Thread({
            try {
                BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val msg = line ?: continue
                        Platform.runLater { handleHostEvent(msg) }
                    }
                }
            } catch (_: Exception) {
            }
        }, "rdp-host-reader-${connection.id}").apply {
            isDaemon = true
            start()
        }
    }

    private fun handleHostEvent(msg: String) {
        when {
            msg.startsWith("READY:") -> {
                statusBadge.text = "Conectando..."
                syncBounds()
                if (!tab.isSelected) {
                    sendCommand("VISIBLE 0")
                }
            }
            msg == "CONNECTED" -> {
                statusBadge.text = "Conectado"
                placeholderLabel.text = ""
                onStatusMessage("Sesión RDP '${connection.nombre}' conectada en pestaña.")
            }
            msg.startsWith("DISCONNECTED") -> {
                statusBadge.text = "Desconectado"
                placeholderLabel.text = "Sesión finalizada. Pulsa 'Reconectar' para volver a abrir."
                onStatusMessage("Sesión RDP '${connection.nombre}' desconectada.")
            }
            msg.startsWith("SCREENSHOT_OK:") -> {
                val savedPath = msg.removePrefix("SCREENSHOT_OK:")
                onStatusMessage("Captura guardada en $savedPath")
            }
            msg.startsWith("ERROR:") -> {
                val err = msg.removePrefix("ERROR:")
                statusBadge.text = "Error"
                placeholderLabel.text = err
                onStatusMessage("RDP '${connection.nombre}': $err")
            }
        }
    }

    private fun syncBounds() {
        if (disposed || !tab.isSelected) return
        val hwnd = stageHwnd ?: return
        val bounds = Win32WindowHelper.computeClientBounds(hostPane, hwnd) ?: return
        if (bounds == lastBounds) return
        lastBounds = bounds
        sendCommand("BOUNDS ${bounds.x} ${bounds.y} ${bounds.width} ${bounds.height}")
    }

    private fun captureScreenshot() {
        val capturesDir: Path = RdpFileService.defaultManagedDirectory().resolve("Capturas")
        val safeName = connection.nombre.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "rdp" }
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val outputPath = capturesDir.resolve("${safeName}_$stamp.png").toAbsolutePath().toString()
        val pathB64 = Base64.getEncoder().encodeToString(outputPath.toByteArray(StandardCharsets.UTF_8))
        sendCommand("SCREENSHOT_B64 $pathB64")
    }

    private fun sendCommand(command: String) {
        if (disposed) return
        sendLine(command)
    }

    @Synchronized
    private fun sendLine(line: String) {
        runCatching {
            writer?.let {
                it.write(line)
                it.newLine()
                it.flush()
            }
        }
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        sendLine("EXIT")
        runCatching { writer?.close() }
        writer = null
        val proc = process
        process = null
        if (proc != null && proc.isAlive) {
            Thread({
                runCatching {
                    if (!proc.waitFor(1, java.util.concurrent.TimeUnit.SECONDS)) {
                        proc.destroyForcibly()
                    }
                }
            }, "rdp-host-cleanup").apply {
                isDaemon = true
                start()
            }
        }
        onClosed(this)
    }
}
