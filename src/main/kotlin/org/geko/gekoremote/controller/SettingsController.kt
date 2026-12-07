package org.geko.gekoremote.controller

import atlantafx.base.theme.Styles
import javafx.fxml.FXML
import javafx.scene.control.Button
import javafx.scene.control.CheckBox
import javafx.scene.control.TextField
import javafx.stage.FileChooser
import javafx.stage.Stage
import org.geko.gekoremote.model.AppSettings
import org.geko.gekoremote.repository.SettingsRepository

/**
 * Controlador del diálogo de preferencias (ping previo y rutas de clientes externos).
 */
class SettingsController {

    @FXML private lateinit var pingBeforeConnectCheck: CheckBox
    @FXML private lateinit var sshCommandField: TextField
    @FXML private lateinit var puttyPathField: TextField
    @FXML private lateinit var vncPathField: TextField
    @FXML private lateinit var ssmsPathField: TextField
    @FXML private lateinit var saveButton: Button

    private lateinit var settingsRepository: SettingsRepository
    private var currentSettings: AppSettings = AppSettings()
    var savedSettings: AppSettings? = null
        private set

    @FXML
    fun initialize() {
        saveButton.styleClass.add(Styles.ACCENT)
    }

    fun initData(settingsRepository: SettingsRepository, current: AppSettings) {
        this.settingsRepository = settingsRepository
        this.currentSettings = current

        pingBeforeConnectCheck.isSelected = current.pingBeforeConnect
        sshCommandField.text = current.sshCommand
        puttyPathField.text = current.puttyPath
        vncPathField.text = current.vncPath
        ssmsPathField.text = current.ssmsPath
    }

    @FXML
    private fun onBrowsePutty() = browseExecutable("Seleccionar PuTTY", puttyPathField)

    @FXML
    private fun onBrowseVnc() = browseExecutable("Seleccionar visor VNC", vncPathField)

    @FXML
    private fun onBrowseSsms() = browseExecutable("Seleccionar SSMS", ssmsPathField)

    @FXML
    private fun onSave() {
        val updated = currentSettings.copy(
            pingBeforeConnect = pingBeforeConnectCheck.isSelected,
            sshCommand = sshCommandField.text.trim().ifBlank { "ssh.exe" },
            puttyPath = puttyPathField.text.trim().ifBlank { "putty.exe" },
            vncPath = vncPathField.text.trim().ifBlank { "vncviewer.exe" },
            ssmsPath = ssmsPathField.text.trim().ifBlank { "ssms.exe" }
        )
        settingsRepository.save(updated)
        savedSettings = updated
        closeWindow()
    }

    @FXML
    private fun onCancel() {
        savedSettings = null
        closeWindow()
    }

    private fun browseExecutable(titleText: String, targetField: TextField) {
        val chooser = FileChooser().apply {
            title = titleText
            extensionFilters.add(FileChooser.ExtensionFilter("Ejecutables (*.exe)", "*.exe"))
        }
        val selected = chooser.showOpenDialog(targetField.scene.window) ?: return
        targetField.text = selected.absolutePath
    }

    private fun closeWindow() {
        (saveButton.scene.window as? Stage)?.close()
    }
}
