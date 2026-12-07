package org.geko.gekoremote.controller

import atlantafx.base.theme.Styles
import javafx.fxml.FXML
import javafx.scene.control.Button
import javafx.scene.control.CheckBox
import javafx.scene.control.ColorPicker
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.control.PasswordField
import javafx.scene.control.TextArea
import javafx.scene.control.TextField
import javafx.scene.control.ToggleButton
import javafx.scene.paint.Color
import javafx.stage.FileChooser
import javafx.stage.Stage
import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.model.ConnectionType
import org.geko.gekoremote.service.ConnectionService
import java.io.File

/**
 * Controlador del formulario modal para crear y editar conexiones.
 */
class ConnectionFormController {

    @FXML private lateinit var formTitleLabel: Label
    @FXML private lateinit var errorLabel: Label
    @FXML private lateinit var nameField: TextField
    @FXML private lateinit var typeComboBox: ComboBox<ConnectionType>
    @FXML private lateinit var clientField: TextField
    @FXML private lateinit var groupField: TextField
    @FXML private lateinit var ipField: TextField
    @FXML private lateinit var portField: TextField
    @FXML private lateinit var rdpPathField: TextField
    @FXML private lateinit var usernameField: TextField
    @FXML private lateinit var passwordField: PasswordField
    @FXML private lateinit var visiblePasswordField: TextField
    @FXML private lateinit var showPasswordToggle: ToggleButton
    @FXML private lateinit var tagsField: TextField
    @FXML private lateinit var colorPicker: ColorPicker
    @FXML private lateinit var favoriteCheckBox: CheckBox
    @FXML private lateinit var descriptionField: TextArea
    @FXML private lateinit var saveButton: Button

    private lateinit var connectionService: ConnectionService
    private var editingConnection: Connection? = null
    var savedConnection: Connection? = null
        private set

    @FXML
    fun initialize() {
        saveButton.styleClass.add(Styles.ACCENT)
        typeComboBox.items.setAll(ConnectionType.entries)
        typeComboBox.selectionModel.select(ConnectionType.RDP)
        portField.text = ConnectionType.RDP.defaultPort.toString()
        colorPicker.value = Color.web(Connection.DEFAULT_COLOR)

        // Sincronizar campo oculto y visible de contraseña
        visiblePasswordField.textProperty().bindBidirectional(passwordField.textProperty())
        showPasswordToggle.selectedProperty().addListener { _, _, show ->
            visiblePasswordField.isVisible = show
            visiblePasswordField.isManaged = show
            passwordField.isVisible = !show
            passwordField.isManaged = !show
            showPasswordToggle.text = if (show) "Ocultar" else "Ver"
        }

        typeComboBox.valueProperty().addListener { _, oldType, newType ->
            if (newType == null) return@addListener
            val currentPort = portField.text.trim().toIntOrNull()
            val shouldReplaceDefault = portField.text.isBlank() ||
                (oldType != null && currentPort == oldType.defaultPort)
            if (shouldReplaceDefault && newType.defaultPort > 0) {
                portField.text = newType.defaultPort.toString()
            }
        }
    }

    fun initData(connectionService: ConnectionService, existing: Connection?) {
        this.connectionService = connectionService
        this.editingConnection = existing

        if (existing != null) {
            formTitleLabel.text = "Editar conexión"
            nameField.text = existing.nombre
            typeComboBox.selectionModel.select(existing.tipo)
            clientField.text = existing.cliente
            groupField.text = existing.grupo
            ipField.text = existing.ip
            portField.text = if (existing.puerto > 0) existing.puerto.toString() else ""
            rdpPathField.text = existing.rutaRdp
            usernameField.text = existing.usuario
            passwordField.text = existing.password
            tagsField.text = existing.tags
            favoriteCheckBox.isSelected = existing.favorito
            descriptionField.text = existing.descripcion
            colorPicker.value = runCatching { Color.web(existing.color) }
                .getOrDefault(Color.web(Connection.DEFAULT_COLOR))
        } else {
            formTitleLabel.text = "Nueva conexión"
        }
    }

    @FXML
    private fun onBrowseRdp() {
        val chooser = FileChooser().apply {
            title = "Seleccionar archivo RDP"
            extensionFilters.add(FileChooser.ExtensionFilter("Archivos RDP (*.rdp)", "*.rdp"))
            val currentPath = rdpPathField.text.trim()
            if (currentPath.isNotBlank()) {
                val parent = File(currentPath).parentFile
                if (parent != null && parent.exists()) {
                    initialDirectory = parent
                }
            } else {
                val managedDir = org.geko.gekoremote.service.RdpFileService.defaultManagedDirectory().toFile()
                if (managedDir.exists()) {
                    initialDirectory = managedDir
                }
            }
        }

        val selected = chooser.showOpenDialog(rdpPathField.scene.window) ?: return
        rdpPathField.text = selected.absolutePath
        typeComboBox.selectionModel.select(ConnectionType.RDP)

        val parsed = runCatching { connectionService.parseRdpFile(selected.toPath()) }.getOrNull()
        if (parsed != null) {
            if (nameField.text.isBlank() && parsed.nombre.isNotBlank()) {
                nameField.text = parsed.nombre
            }
            if (parsed.ip.isNotBlank()) {
                ipField.text = parsed.ip
            }
            if (parsed.puerto in 1..65535) {
                portField.text = parsed.puerto.toString()
            }
            if (parsed.usuario.isNotBlank()) {
                usernameField.text = parsed.usuario
            }
            if (parsed.password.isNotBlank()) {
                passwordField.text = parsed.password
            }
        } else if (nameField.text.isBlank()) {
            nameField.text = selected.nameWithoutExtension
        }
    }

    @FXML
    private fun onSave() {
        hideError()
        val selectedType = typeComboBox.value ?: ConnectionType.RDP
        val parsedPort = parsePort(portField.text, selectedType) ?: return

        val base = editingConnection
        val candidate = Connection(
            id = base?.id ?: 0L,
            nombre = nameField.text.orEmpty(),
            cliente = clientField.text.orEmpty(),
            grupo = groupField.text.orEmpty(),
            ip = ipField.text.orEmpty(),
            puerto = parsedPort,
            tipo = selectedType,
            usuario = usernameField.text.orEmpty(),
            password = passwordField.text.orEmpty(),
            rutaRdp = rdpPathField.text.orEmpty(),
            descripcion = descriptionField.text.orEmpty(),
            favorito = favoriteCheckBox.isSelected,
            ultimaConexion = base?.ultimaConexion,
            cantidadConexiones = base?.cantidadConexiones ?: 0,
            color = toHex(colorPicker.value),
            icono = base?.icono ?: Connection.DEFAULT_ICON,
            tags = tagsField.text.orEmpty()
        )

        try {
            savedConnection = connectionService.save(candidate)
            closeWindow()
        } catch (ex: IllegalArgumentException) {
            showError(ex.message ?: "Revisa los campos obligatorios.")
        } catch (ex: Exception) {
            showError("No se pudo guardar la conexión: ${ex.message}")
        }
    }

    @FXML
    private fun onCancel() {
        savedConnection = null
        closeWindow()
    }

    private fun parsePort(raw: String, type: ConnectionType): Int? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return if (type.defaultPort > 0) type.defaultPort else 3389
        }
        val port = trimmed.toIntOrNull()
        if (port == null || port !in 1..65535) {
            showError("El puerto debe ser un número entero entre 1 y 65535.")
            return null
        }
        return port
    }

    private fun toHex(color: Color): String {
        val r = (color.red * 255).toInt().coerceIn(0, 255)
        val g = (color.green * 255).toInt().coerceIn(0, 255)
        val b = (color.blue * 255).toInt().coerceIn(0, 255)
        return String.format("#%02X%02X%02X", r, g, b)
    }

    private fun showError(message: String) {
        errorLabel.text = message
        errorLabel.isVisible = true
        errorLabel.isManaged = true
    }

    private fun hideError() {
        errorLabel.isVisible = false
        errorLabel.isManaged = false
    }

    private fun closeWindow() {
        (saveButton.scene.window as? Stage)?.close()
    }
}
