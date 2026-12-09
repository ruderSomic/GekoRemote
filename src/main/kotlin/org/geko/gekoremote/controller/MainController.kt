package org.geko.gekoremote.controller

import atlantafx.base.theme.PrimerDark
import atlantafx.base.theme.PrimerLight
import atlantafx.base.theme.Styles
import javafx.application.Application
import javafx.application.Platform
import javafx.beans.property.SimpleIntegerProperty
import javafx.beans.property.SimpleStringProperty
import javafx.collections.FXCollections
import javafx.fxml.FXML
import javafx.fxml.FXMLLoader
import javafx.scene.Parent
import javafx.scene.Scene
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonBar
import javafx.scene.control.ButtonType
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.control.ListView
import javafx.scene.control.MenuButton
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.control.Tab
import javafx.scene.control.TabPane
import javafx.scene.control.TableColumn
import javafx.scene.control.TableRow
import javafx.scene.control.TableView
import javafx.scene.control.TextField
import javafx.scene.control.TextInputDialog
import javafx.scene.control.ToggleButton
import javafx.scene.input.KeyCode
import javafx.scene.layout.Region
import javafx.scene.layout.VBox
import javafx.stage.DirectoryChooser
import javafx.stage.FileChooser
import javafx.stage.Modality
import javafx.stage.Stage
import org.geko.gekoremote.GekoRemoteApplication
import org.geko.gekoremote.model.AppSettings
import org.geko.gekoremote.model.Connection
import org.geko.gekoremote.model.ConnectionType
import org.geko.gekoremote.repository.SettingsRepository
import org.geko.gekoremote.service.ConnectionService
import org.geko.gekoremote.service.ExportService
import org.geko.gekoremote.service.ImportService
import org.geko.gekoremote.service.LaunchResult
import org.geko.gekoremote.service.LaunchService
import org.geko.gekoremote.service.PingResult
import org.geko.gekoremote.service.PingService
import org.geko.gekoremote.service.RdpFileService
import org.geko.gekoremote.service.RdpHostManager
import org.geko.gekoremote.util.AppIcons
import org.geko.gekoremote.util.FormatUtils
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Controlador principal de la ventana del Administrador de Conexiones Remotas.
 */
class MainController {

    @FXML private lateinit var searchField: TextField
    @FXML private lateinit var clearSearchButton: Button
    @FXML private lateinit var toolsMenuButton: MenuButton
    @FXML private lateinit var themeToggleButton: ToggleButton
    @FXML private lateinit var newConnectionButton: Button

    @FXML private lateinit var mainTabPane: TabPane
    @FXML private lateinit var connectionsTab: Tab

    @FXML private lateinit var sidebarListView: ListView<SidebarFilter>
    @FXML private lateinit var sectionTitleLabel: Label
    @FXML private lateinit var resultCountBadge: Label

    @FXML private lateinit var connectionsTable: TableView<Connection>
    @FXML private lateinit var favoriteColumn: TableColumn<Connection, String>
    @FXML private lateinit var nameColumn: TableColumn<Connection, String>
    @FXML private lateinit var clientColumn: TableColumn<Connection, String>
    @FXML private lateinit var endpointColumn: TableColumn<Connection, String>
    @FXML private lateinit var typeColumn: TableColumn<Connection, String>
    @FXML private lateinit var statusColumn: TableColumn<Connection, String>
    @FXML private lateinit var userColumn: TableColumn<Connection, String>
    @FXML private lateinit var lastUsedColumn: TableColumn<Connection, String>
    @FXML private lateinit var usageCountColumn: TableColumn<Connection, Number>

    @FXML private lateinit var emptyDetailBox: VBox
    @FXML private lateinit var detailContentBox: VBox
    @FXML private lateinit var detailColorDot: Region
    @FXML private lateinit var detailNameLabel: Label
    @FXML private lateinit var detailSubtitleLabel: Label
    @FXML private lateinit var connectButton: Button
    @FXML private lateinit var pingButton: Button
    @FXML private lateinit var favoriteDetailButton: Button
    @FXML private lateinit var editButton: Button
    @FXML private lateinit var deleteButton: Button
    @FXML private lateinit var detailEndpointLabel: Label
    @FXML private lateinit var detailTypeLabel: Label
    @FXML private lateinit var detailPingStatusLabel: Label
    @FXML private lateinit var detailRdpPathLabel: Label
    @FXML private lateinit var detailUserLabel: Label
    @FXML private lateinit var detailPasswordLabel: Label
    @FXML private lateinit var revealPasswordToggle: ToggleButton
    @FXML private lateinit var copyIpButton: Button
    @FXML private lateinit var copyUserButton: Button
    @FXML private lateinit var copyPasswordButton: Button
    @FXML private lateinit var detailTagsLabel: Label
    @FXML private lateinit var detailDescriptionLabel: Label
    @FXML private lateinit var detailLastUsedLabel: Label
    @FXML private lateinit var detailUsageCountLabel: Label

    @FXML private lateinit var statusLabel: Label

    private lateinit var connectionService: ConnectionService
    private lateinit var launchService: LaunchService
    private lateinit var importService: ImportService
    private lateinit var exportService: ExportService
    private lateinit var pingService: PingService
    private var rdpHostManager: RdpHostManager = RdpHostManager()
    private var settingsRepository: SettingsRepository? = null
    private var currentSettings: AppSettings = AppSettings()

    private var allConnections: List<Connection> = emptyList()
    private val visibleConnections = FXCollections.observableArrayList<Connection>()
    private val pingResults = ConcurrentHashMap<Long, PingResult>()
    private val probingIds = ConcurrentHashMap.newKeySet<Long>()
    private val activeRdpTabs = ConcurrentHashMap<Long, EmbeddedRdpTab>()
    private val networkExecutor = Executors.newFixedThreadPool(4) { runnable ->
        Thread(runnable, "gekoremote-net-probe").apply { isDaemon = true }
    }

    sealed interface SidebarFilter {
        val label: String
        val count: Int

        data class All(override val count: Int) : SidebarFilter {
            override val label: String = "Todas"
            override fun toString(): String = "Todas ($count)"
        }

        data class Favorites(override val count: Int) : SidebarFilter {
            override val label: String = "Favoritos"
            override fun toString(): String = "★ Favoritos ($count)"
        }

        data class History(override val count: Int) : SidebarFilter {
            override val label: String = "Historial reciente"
            override fun toString(): String = "🕒 Historial ($count)"
        }

        data class Client(val clientName: String, override val count: Int) : SidebarFilter {
            override val label: String = clientName
            override fun toString(): String = "$clientName ($count)"
        }

        data class NoClient(override val count: Int) : SidebarFilter {
            override val label: String = "Sin cliente"
            override fun toString(): String = "Sin cliente ($count)"
        }
    }

    @FXML
    fun initialize() {
        applyAtlantaFxClasses()
        configureTable()
        configureSearch()
        configureSidebar()
    }

    fun initServices(
        connectionService: ConnectionService,
        launchService: LaunchService,
        importService: ImportService,
        exportService: ExportService,
        pingService: PingService = PingService(),
        rdpHostManager: RdpHostManager = RdpHostManager(),
        settingsRepository: SettingsRepository? = null,
        initialSettings: AppSettings = AppSettings()
    ) {
        this.connectionService = connectionService
        this.launchService = launchService
        this.importService = importService
        this.exportService = exportService
        this.pingService = pingService
        this.rdpHostManager = rdpHostManager
        this.settingsRepository = settingsRepository
        this.currentSettings = initialSettings

        syncThemeToggleUI()
        reloadConnections()
    }

    fun shutdownAllSessions() {
        activeRdpTabs.values.toList().forEach { it.dispose() }
        activeRdpTabs.clear()
    }

    private fun applyAtlantaFxClasses() {
        newConnectionButton.styleClass.add(Styles.ACCENT)
        connectButton.styleClass.add(Styles.ACCENT)
        pingButton.styleClass.add(Styles.BUTTON_OUTLINED)
        editButton.styleClass.add(Styles.BUTTON_OUTLINED)
        deleteButton.styleClass.addAll(Styles.BUTTON_OUTLINED, Styles.DANGER)
        toolsMenuButton.styleClass.add(Styles.BUTTON_OUTLINED)
        clearSearchButton.styleClass.add(Styles.FLAT)
        copyIpButton.styleClass.add(Styles.FLAT)
        copyUserButton.styleClass.add(Styles.FLAT)
        copyPasswordButton.styleClass.add(Styles.FLAT)
        connectionsTable.styleClass.add(Styles.STRIPED)
    }

    private fun configureTable() {
        connectionsTable.items = visibleConnections
        connectionsTable.placeholder = Label("No hay conexiones registradas o que coincidan con tu búsqueda.")

        favoriteColumn.setCellValueFactory { cell ->
            SimpleStringProperty(if (cell.value.favorito) "★" else "☆")
        }
        nameColumn.setCellValueFactory { cell ->
            SimpleStringProperty(cell.value.nombre)
        }
        clientColumn.setCellValueFactory { cell ->
            val c = cell.value
            val text = listOf(c.cliente, c.grupo).filter { it.isNotBlank() }.joinToString(" / ")
            SimpleStringProperty(text.ifBlank { "-" })
        }
        endpointColumn.setCellValueFactory { cell ->
            SimpleStringProperty(cell.value.endpointLabel())
        }
        typeColumn.setCellValueFactory { cell ->
            SimpleStringProperty(cell.value.tipo.displayName)
        }
        statusColumn.setCellValueFactory { cell ->
            val id = cell.value.id
            val label = when {
                id in probingIds -> "Probando..."
                pingResults.containsKey(id) -> formatTablePing(pingResults.getValue(id))
                else -> "-"
            }
            SimpleStringProperty(label)
        }
        userColumn.setCellValueFactory { cell ->
            SimpleStringProperty(cell.value.usuario.ifBlank { "-" })
        }
        lastUsedColumn.setCellValueFactory { cell ->
            SimpleStringProperty(FormatUtils.formatDateTime(cell.value.ultimaConexion))
        }
        usageCountColumn.setCellValueFactory { cell ->
            SimpleIntegerProperty(cell.value.cantidadConexiones)
        }

        connectionsTable.selectionModel.selectedItemProperty().addListener { _, _, selected ->
            revealPasswordToggle.isSelected = false
            updateDetailPane(selected)
        }

        connectionsTable.setRowFactory {
            val row = TableRow<Connection>()
            row.setOnMouseClicked { event ->
                if (event.clickCount == 2 && !row.isEmpty) {
                    launchConnection(row.item)
                }
            }
            val menu = buildRowContextMenu(row)
            row.contextMenuProperty().bind(
                javafx.beans.binding.Bindings.`when`(row.emptyProperty())
                    .then(null as ContextMenu?)
                    .otherwise(menu)
            )
            row
        }

        connectionsTable.setOnKeyPressed { event ->
            if (event.code == KeyCode.ENTER) {
                connectionsTable.selectionModel.selectedItem?.let { launchConnection(it) }
            }
        }
    }

    private fun buildRowContextMenu(row: TableRow<Connection>): ContextMenu {
        val connectItem = MenuItem("Conectar").apply {
            setOnAction { row.item?.let { launchConnection(it) } }
        }
        val connectExternalItem = MenuItem("Abrir en ventana externa (mstsc)").apply {
            setOnAction { row.item?.let { launchExternal(it) } }
        }
        val pingItem = MenuItem("Probar Ping / Puerto").apply {
            setOnAction { row.item?.let { probeConnectionAsync(it) } }
        }
        val editItem = MenuItem("Editar").apply {
            setOnAction { row.item?.let { openConnectionForm(it) } }
        }
        val favoriteItem = MenuItem("Alternar favorito").apply {
            setOnAction { row.item?.let { toggleFavorite(it) } }
        }
        val copyIpItem = MenuItem("Copiar IP").apply {
            setOnAction { row.item?.let { copyField(it.ip, "IP") } }
        }
        val copyUserItem = MenuItem("Copiar usuario").apply {
            setOnAction { row.item?.let { copyField(it.usuario, "Usuario") } }
        }
        val copyPassItem = MenuItem("Copiar contraseña").apply {
            setOnAction { row.item?.let { copyField(it.password, "Contraseña") } }
        }
        val deleteItem = MenuItem("Eliminar").apply {
            setOnAction { row.item?.let { deleteConnection(it) } }
        }

        return ContextMenu(
            connectItem,
            connectExternalItem,
            pingItem,
            editItem,
            favoriteItem,
            SeparatorMenuItem(),
            copyIpItem,
            copyUserItem,
            copyPassItem,
            SeparatorMenuItem(),
            deleteItem
        )
    }

    private fun configureSearch() {
        searchField.textProperty().addListener { _, _, newValue ->
            val hasText = !newValue.isNullOrBlank()
            clearSearchButton.isVisible = hasText
            clearSearchButton.isManaged = hasText
            if (hasText && mainTabPane.selectionModel.selectedItem != connectionsTab) {
                mainTabPane.selectionModel.select(connectionsTab)
            }
            applyFilters()
        }
    }

    private fun configureSidebar() {
        sidebarListView.selectionModel.selectedItemProperty().addListener { _, _, selected ->
            if (selected != null) {
                sectionTitleLabel.text = when (selected) {
                    is SidebarFilter.All -> "Todas las conexiones"
                    is SidebarFilter.Favorites -> "Conexiones favoritas"
                    is SidebarFilter.History -> "Historial de conexiones recientes"
                    is SidebarFilter.Client -> "Cliente: ${selected.clientName}"
                    is SidebarFilter.NoClient -> "Conexiones sin cliente"
                }
                applyFilters()
            }
        }
    }

    private fun reloadConnections(selectId: Long? = null) {
        val previousSelectedId = selectId ?: connectionsTable.selectionModel.selectedItem?.id
        val previousFilter = sidebarListView.selectionModel.selectedItem

        allConnections = connectionService.getAll()
        refreshSidebar(previousFilter)
        applyFilters(previousSelectedId)
    }

    private fun refreshSidebar(previousFilter: SidebarFilter?) {
        val clients = allConnections
            .map { it.cliente.trim() }
            .filter { it.isNotEmpty() }
            .groupingBy { it }
            .eachCount()
            .toSortedMap(String.CASE_INSENSITIVE_ORDER)

        val noClientCount = allConnections.count { it.cliente.isBlank() }
        val favoritesCount = allConnections.count { it.favorito }
        val historyCount = allConnections.count { it.ultimaConexion != null }

        val items = mutableListOf<SidebarFilter>(
            SidebarFilter.All(allConnections.size),
            SidebarFilter.Favorites(favoritesCount),
            SidebarFilter.History(historyCount)
        )
        clients.forEach { (clientName, count) ->
            items.add(SidebarFilter.Client(clientName, count))
        }
        if (noClientCount > 0 && clients.isNotEmpty()) {
            items.add(SidebarFilter.NoClient(noClientCount))
        }

        sidebarListView.items.setAll(items)

        val restoredIndex = when (previousFilter) {
            is SidebarFilter.Favorites -> items.indexOfFirst { it is SidebarFilter.Favorites }
            is SidebarFilter.History -> items.indexOfFirst { it is SidebarFilter.History }
            is SidebarFilter.Client -> items.indexOfFirst {
                it is SidebarFilter.Client && it.clientName.equals(previousFilter.clientName, ignoreCase = true)
            }
            is SidebarFilter.NoClient -> items.indexOfFirst { it is SidebarFilter.NoClient }
            else -> 0
        }.coerceAtLeast(0)

        sidebarListView.selectionModel.select(restoredIndex)
    }

    private fun applyFilters(selectId: Long? = connectionsTable.selectionModel.selectedItem?.id) {
        val selectedFilter = sidebarListView.selectionModel.selectedItem
        val favoritesOnly = selectedFilter is SidebarFilter.Favorites
        val historyOnly = selectedFilter is SidebarFilter.History
        val clientFilter = when (selectedFilter) {
            is SidebarFilter.Client -> selectedFilter.clientName
            is SidebarFilter.NoClient -> ConnectionService.NO_CLIENT_FILTER
            else -> null
        }

        val baseFiltered = connectionService.filter(
            connections = allConnections,
            query = searchField.text.orEmpty(),
            clientFilter = clientFilter,
            favoritesOnly = favoritesOnly
        )

        val finalFiltered = if (historyOnly) {
            baseFiltered
                .filter { it.ultimaConexion != null }
                .sortedByDescending { it.ultimaConexion }
        } else {
            baseFiltered
        }

        visibleConnections.setAll(finalFiltered)
        resultCountBadge.text = finalFiltered.size.toString()

        if (selectId != null) {
            val match = finalFiltered.firstOrNull { it.id == selectId }
            if (match != null) {
                connectionsTable.selectionModel.select(match)
                updateDetailPane(match)
            } else {
                updateDetailPane(null)
            }
        } else {
            updateDetailPane(connectionsTable.selectionModel.selectedItem)
        }
    }

    private fun updateDetailPane(connection: Connection?) {
        if (connection == null) {
            emptyDetailBox.isVisible = true
            emptyDetailBox.isManaged = true
            detailContentBox.isVisible = false
            detailContentBox.isManaged = false
            return
        }

        emptyDetailBox.isVisible = false
        emptyDetailBox.isManaged = false
        detailContentBox.isVisible = true
        detailContentBox.isManaged = true

        detailColorDot.style = "-fx-background-color: ${connection.color};"
        detailNameLabel.text = connection.nombre
        val subtitle = listOf(connection.cliente, connection.grupo)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        detailSubtitleLabel.text = subtitle.ifBlank { "Sin cliente ni grupo" }
        favoriteDetailButton.text = if (connection.favorito) "★" else "☆"
        connectButton.text = connectButtonLabel(connection.tipo)

        detailEndpointLabel.text = connection.endpointLabel()
        detailTypeLabel.text = connection.tipo.displayName
        detailPingStatusLabel.text = when {
            connection.id in probingIds -> "Verificando disponibilidad..."
            pingResults.containsKey(connection.id) -> pingResults.getValue(connection.id).statusLabel()
            else -> "Sin verificar (pulsa Ping)"
        }
        detailRdpPathLabel.text = when {
            connection.rutaRdp.isNotBlank() -> connection.rutaRdp
            connection.tipo == ConnectionType.RDP -> "Se creará al conectarse en Documentos\\ConexionRemota"
            else -> "No aplica (${connection.tipo.displayName})"
        }
        detailUserLabel.text = connection.usuario.ifBlank { "-" }
        refreshPasswordLabel(connection)
        detailTagsLabel.text = connection.tags.ifBlank { "-" }
        detailDescriptionLabel.text = connection.descripcion.ifBlank { "-" }
        detailLastUsedLabel.text = FormatUtils.formatDateTime(connection.ultimaConexion)
        detailUsageCountLabel.text = connection.cantidadConexiones.toString()
    }

    private fun connectButtonLabel(type: ConnectionType): String = when (type) {
        ConnectionType.RDP -> "Conectar RDP"
        ConnectionType.SSH -> "Conectar SSH"
        ConnectionType.PUTTY -> "Abrir PuTTY"
        ConnectionType.VNC -> "Conectar VNC"
        ConnectionType.SQL_SERVER -> "Abrir SQL Server"
        ConnectionType.SHARED_FOLDER -> "Abrir carpeta"
        ConnectionType.ADMIN_URL -> "Abrir URL"
        ConnectionType.OTHER -> "Conectar"
    }

    private fun formatTablePing(result: PingResult): String = when {
        result.port > 0 && result.portOpen -> "● OK (${result.latencyMs ?: 0} ms)"
        result.port > 0 && result.icmpReachable -> "◐ Puerto cerrado"
        result.port == 0 && result.icmpReachable -> "● OK (${result.latencyMs ?: 0} ms)"
        else -> "○ Sin respuesta"
    }

    private fun refreshPasswordLabel(connection: Connection) {
        if (connection.password.isEmpty()) {
            detailPasswordLabel.text = "(Sin contraseña)"
            revealPasswordToggle.isDisable = true
            copyPasswordButton.isDisable = true
        } else {
            revealPasswordToggle.isDisable = false
            copyPasswordButton.isDisable = false
            detailPasswordLabel.text = if (revealPasswordToggle.isSelected) {
                connection.password
            } else {
                "••••••••"
            }
        }
        revealPasswordToggle.text = if (revealPasswordToggle.isSelected) "Ocultar" else "Ver"
    }

    @FXML
    private fun onClearSearch() {
        searchField.clear()
        searchField.requestFocus()
    }

    @FXML
    private fun onToggleTheme() {
        val nextDark = !themeToggleButton.isSelected
        currentSettings = currentSettings.copy(darkTheme = nextDark)
        settingsRepository?.save(currentSettings)
        applyTheme(nextDark)
    }

    private fun syncThemeToggleUI() {
        themeToggleButton.isSelected = !currentSettings.darkTheme
        themeToggleButton.text = if (currentSettings.darkTheme) "Tema claro" else "Tema oscuro"
    }

    private fun applyTheme(dark: Boolean) {
        val stylesheet = if (dark) {
            PrimerDark().userAgentStylesheet
        } else {
            PrimerLight().userAgentStylesheet
        }
        Application.setUserAgentStylesheet(stylesheet)
        syncThemeToggleUI()
    }

    @FXML
    private fun onNewConnection() {
        openConnectionForm(null)
    }

    @FXML
    private fun onEditSelected() {
        val selected = connectionsTable.selectionModel.selectedItem ?: return
        openConnectionForm(selected)
    }

    @FXML
    private fun onDeleteSelected() {
        val selected = connectionsTable.selectionModel.selectedItem ?: return
        deleteConnection(selected)
    }

    @FXML
    private fun onConnectSelected() {
        val selected = connectionsTable.selectionModel.selectedItem ?: return
        launchConnection(selected)
    }

    @FXML
    private fun onPingSelected() {
        val selected = connectionsTable.selectionModel.selectedItem ?: return
        probeConnectionAsync(selected)
    }

    @FXML
    private fun onPingAllVisible() {
        val targets = visibleConnections.toList()
        if (targets.isEmpty()) {
            setStatus("No hay conexiones visibles para probar.")
            return
        }
        setStatus("Probando conectividad de ${targets.size} conexiones...")
        targets.forEach { probeConnectionAsync(it, quietStatus = true) }
    }

    @FXML
    private fun onToggleFavoriteSelected() {
        val selected = connectionsTable.selectionModel.selectedItem ?: return
        toggleFavorite(selected)
    }

    @FXML
    private fun onToggleRevealPassword() {
        val selected = connectionsTable.selectionModel.selectedItem ?: return
        refreshPasswordLabel(selected)
    }

    @FXML
    private fun onCopyIp() {
        val selected = connectionsTable.selectionModel.selectedItem ?: return
        copyField(selected.ip, "IP")
    }

    @FXML
    private fun onCopyUser() {
        val selected = connectionsTable.selectionModel.selectedItem ?: return
        copyField(selected.usuario, "Usuario")
    }

    @FXML
    private fun onCopyPassword() {
        val selected = connectionsTable.selectionModel.selectedItem ?: return
        copyField(selected.password, "Contraseña")
    }

    @FXML
    private fun onImportRdpFolder() {
        val chooser = DirectoryChooser().apply {
            title = "Seleccionar carpeta con archivos .rdp"
            val defaultDir = RdpFileService.defaultManagedDirectory().toFile()
            if (defaultDir.exists()) {
                initialDirectory = defaultDir
            }
        }
        val folder = chooser.showDialog(connectionsTable.scene.window) ?: return
        val clientName = askOptionalClientName("Importar carpeta: ${folder.name}")
        val result = importService.importDirectory(folder.toPath(), defaultClient = clientName)
        handleImportResult(result)
    }

    @FXML
    private fun onImportRdpFiles() {
        val chooser = FileChooser().apply {
            title = "Seleccionar archivos .rdp"
            extensionFilters.add(FileChooser.ExtensionFilter("Archivos RDP (*.rdp)", "*.rdp"))
            val defaultDir = RdpFileService.defaultManagedDirectory().toFile()
            if (defaultDir.exists()) {
                initialDirectory = defaultDir
            }
        }
        val files = chooser.showOpenMultipleDialog(connectionsTable.scene.window) ?: return
        if (files.isEmpty()) return
        val clientName = askOptionalClientName("Importar ${files.size} archivos .rdp")
        val result = importService.importFiles(files.map { it.toPath() }, defaultClient = clientName)
        handleImportResult(result)
    }

    @FXML
    private fun onExportJson() {
        val targets = if (visibleConnections.isNotEmpty()) visibleConnections.toList() else allConnections
        if (targets.isEmpty()) {
            setStatus("No hay conexiones para exportar.")
            return
        }

        val chooser = FileChooser().apply {
            title = "Exportar conexiones a JSON"
            initialFileName = "gekoremote-conexiones-${timestampSuffix()}.json"
            extensionFilters.add(FileChooser.ExtensionFilter("Archivo JSON (*.json)", "*.json"))
        }
        val targetFile = chooser.showSaveDialog(connectionsTable.scene.window) ?: return

        val withoutPasswords = ButtonType("Sin contraseñas (recomendado)", ButtonBar.ButtonData.YES)
        val withPasswords = ButtonType("Incluir contraseñas", ButtonBar.ButtonData.NO)
        val cancelBtn = ButtonType("Cancelar", ButtonBar.ButtonData.CANCEL_CLOSE)

        val alert = Alert(Alert.AlertType.CONFIRMATION).apply {
            title = "Exportar JSON"
            headerText = "¿Deseas incluir las contraseñas en el archivo JSON?"
            contentText = "Por seguridad se recomienda exportar sin contraseñas en texto plano o usar Respaldar base SQLite (.db)."
            buttonTypes.setAll(withoutPasswords, withPasswords, cancelBtn)
            initOwner(connectionsTable.scene.window)
        }
        val choice = alert.showAndWait().orElse(cancelBtn)
        if (choice == cancelBtn) return

        val includePasswords = (choice == withPasswords)
        exportService.exportToJson(targets, targetFile.toPath(), includePasswords = includePasswords)
        setStatus("Exportadas ${targets.size} conexiones a ${targetFile.name}.")
    }

    @FXML
    private fun onBackupSqlite() {
        val chooser = FileChooser().apply {
            title = "Respaldar base de datos SQLite"
            initialFileName = "gekoremote-backup-${timestampSuffix()}.db"
            extensionFilters.add(FileChooser.ExtensionFilter("Base de datos SQLite (*.db)", "*.db"))
        }
        val targetFile = chooser.showSaveDialog(connectionsTable.scene.window) ?: return
        try {
            exportService.backupSqlite(targetFile.toPath())
            setStatus("Respaldo SQLite guardado en ${targetFile.name}.")
        } catch (ex: Exception) {
            Alert(Alert.AlertType.ERROR).apply {
                title = "Error al respaldar"
                headerText = "No se pudo crear el respaldo SQLite"
                contentText = ex.message
                initOwner(connectionsTable.scene.window)
            }.showAndWait()
        }
    }

    @FXML
    private fun onOpenSettings() {
        val repo = settingsRepository ?: return
        val loader = FXMLLoader(
            GekoRemoteApplication::class.java.getResource("/org/geko/gekoremote/view/settings-dialog.fxml")
        )
        val root: Parent = loader.load()
        val controller = loader.getController<SettingsController>()
        controller.initData(repo, currentSettings)

        val scene = Scene(root)
        GekoRemoteApplication::class.java.getResource("/org/geko/gekoremote/view/app.css")
            ?.toExternalForm()
            ?.let { scene.stylesheets.add(it) }

        val dialogStage = Stage().apply {
            title = "Configuración"
            initOwner(connectionsTable.scene.window)
            initModality(Modality.WINDOW_MODAL)
            this.scene = scene
            isResizable = false
        }
        AppIcons.applyTo(dialogStage)
        dialogStage.showAndWait()

        controller.savedSettings?.let { updated ->
            currentSettings = updated
            setStatus("Configuración actualizada.")
        }
    }

    private fun askOptionalClientName(header: String): String {
        val dialog = TextInputDialog("").apply {
            title = "Cliente por defecto (opcional)"
            headerText = header
            contentText = "Asignar cliente (déjalo vacío para omitir):"
            initOwner(connectionsTable.scene.window)
        }
        return dialog.showAndWait().orElse("").trim()
    }

    private fun handleImportResult(result: org.geko.gekoremote.service.ImportResult) {
        if (result.imported.isNotEmpty()) {
            reloadConnections(result.imported.last().id)
        }
        val summary = buildString {
            append("Importadas: ${result.imported.size}\n")
            append("Omitidas (ya existentes): ${result.skippedDuplicates}\n")
            append("Con error: ${result.failedFiles.size}")
            if (result.failedFiles.isNotEmpty()) {
                append("\n\nErrores:\n")
                result.failedFiles.take(5).forEach { (path, msg) ->
                    append("- ${path.fileName}: $msg\n")
                }
            }
        }
        setStatus("Importación finalizada: ${result.imported.size} nuevas, ${result.skippedDuplicates} omitidas.")
        Alert(Alert.AlertType.INFORMATION).apply {
            title = "Importación de archivos .rdp"
            headerText = "Resultado de la importación"
            contentText = summary
            initOwner(connectionsTable.scene.window)
        }.showAndWait()
    }

    private fun openConnectionForm(existing: Connection?) {
        val loader = FXMLLoader(
            GekoRemoteApplication::class.java.getResource("/org/geko/gekoremote/view/connection-form.fxml")
        )
        val root: Parent = loader.load()
        val controller = loader.getController<ConnectionFormController>()
        controller.initData(connectionService, existing)

        val scene = Scene(root)
        GekoRemoteApplication::class.java.getResource("/org/geko/gekoremote/view/app.css")
            ?.toExternalForm()
            ?.let { scene.stylesheets.add(it) }

        val dialogStage = Stage().apply {
            title = if (existing == null) "Nueva conexión" else "Editar: ${existing.nombre}"
            initOwner(connectionsTable.scene.window)
            initModality(Modality.WINDOW_MODAL)
            this.scene = scene
            isResizable = false
        }
        AppIcons.applyTo(dialogStage)
        dialogStage.showAndWait()

        controller.savedConnection?.let { saved ->
            reloadConnections(saved.id)
            setStatus("Conexión '${saved.nombre}' guardada.")
        }
    }

    private fun deleteConnection(connection: Connection) {
        val confirm = Alert(Alert.AlertType.CONFIRMATION).apply {
            title = "Eliminar conexión"
            headerText = "¿Eliminar '${connection.nombre}'?"
            contentText = "Esta acción eliminará la conexión de la base de datos SQLite."
            initOwner(connectionsTable.scene.window)
        }
        val result = confirm.showAndWait()
        if (result.isPresent && result.get() == ButtonType.OK) {
            if (connectionService.delete(connection.id)) {
                pingResults.remove(connection.id)
                reloadConnections()
                setStatus("Conexión '${connection.nombre}' eliminada.")
            }
        }
    }

    private fun toggleFavorite(connection: Connection) {
        val updated = connectionService.toggleFavorite(connection.id) ?: return
        reloadConnections(updated.id)
        val msg = if (updated.favorito) "agregada a favoritos" else "quitada de favoritos"
        setStatus("'${updated.nombre}' $msg.")
    }

    private fun probeConnectionAsync(connection: Connection, quietStatus: Boolean = false) {
        probingIds.add(connection.id)
        connectionsTable.refresh()
        if (connectionsTable.selectionModel.selectedItem?.id == connection.id) {
            updateDetailPane(connection)
        }
        if (!quietStatus) {
            setStatus("Probando conectividad de '${connection.nombre}'...")
        }

        networkExecutor.submit {
            val result = pingService.check(connection)
            Platform.runLater {
                probingIds.remove(connection.id)
                pingResults[connection.id] = result
                connectionsTable.refresh()
                val selected = connectionsTable.selectionModel.selectedItem
                if (selected?.id == connection.id) {
                    updateDetailPane(selected)
                }
                if (!quietStatus) {
                    setStatus("${connection.nombre}: ${result.statusLabel()}")
                }
            }
        }
    }

    private fun launchConnection(connection: Connection) {
        if (currentSettings.pingBeforeConnect && connection.tipo != ConnectionType.OTHER) {
            probingIds.add(connection.id)
            connectionsTable.refresh()
            setStatus("Verificando puerto antes de conectar a '${connection.nombre}'...")

            networkExecutor.submit {
                val pingResult = pingService.check(connection)
                Platform.runLater {
                    probingIds.remove(connection.id)
                    pingResults[connection.id] = pingResult
                    connectionsTable.refresh()
                    if (connectionsTable.selectionModel.selectedItem?.id == connection.id) {
                        updateDetailPane(connection)
                    }

                    if (pingResult.isHealthy) {
                        executeLaunch(connection)
                    } else {
                        val confirm = Alert(Alert.AlertType.CONFIRMATION).apply {
                            title = "Verificación previa"
                            headerText = "'${connection.nombre}' no respondió correctamente"
                            contentText = "${pingResult.statusLabel()}\n\n¿Deseas intentar conectar de todos modos?"
                            initOwner(connectionsTable.scene.window)
                        }
                        val choice = confirm.showAndWait()
                        if (choice.isPresent && choice.get() == ButtonType.OK) {
                            executeLaunch(connection)
                        } else {
                            setStatus("Conexión cancelada: ${pingResult.statusLabel()}")
                        }
                    }
                }
            }
        } else {
            executeLaunch(connection)
        }
    }

    private fun executeLaunch(connection: Connection) {
        if (connection.tipo == ConnectionType.RDP && rdpHostManager.isEmbeddedSupported()) {
            openEmbeddedRdpTab(connection)
            return
        }
        launchExternal(connection)
    }

    private fun openEmbeddedRdpTab(connection: Connection) {
        if (connection.id > 0L) {
            val existing = activeRdpTabs[connection.id]
            if (existing != null && mainTabPane.tabs.contains(existing.tab)) {
                mainTabPane.selectionModel.select(existing.tab)
                setStatus("Mostrando pestaña activa de '${connection.nombre}'.")
                return
            }
        }

        val prepared = connectionService.ensureManagedRdpFile(connection)
        val target = rdpHostManager.resolveTarget(prepared).getOrElse { err ->
            setStatus(err.message ?: "No se pudo preparar la sesión RDP.")
            Alert(Alert.AlertType.WARNING).apply {
                title = "No se pudo abrir la conexión"
                headerText = connection.nombre
                contentText = err.message
                initOwner(connectionsTable.scene.window)
            }.showAndWait()
            return
        }

        val stage = connectionsTable.scene.window as? Stage ?: run {
            launchExternal(prepared)
            return
        }

        val rdpTab = EmbeddedRdpTab(
            connection = prepared,
            target = target,
            rdpHostManager = rdpHostManager,
            onStatusMessage = { msg -> setStatus(msg) },
            onOpenExternal = { conn -> launchExternal(conn) },
            onClosed = { closedTab ->
                activeRdpTabs.remove(closedTab.connection.id, closedTab)
                mainTabPane.tabs.remove(closedTab.tab)
            }
        )

        if (prepared.id > 0L) {
            activeRdpTabs[prepared.id] = rdpTab
            connectionService.recordLaunch(prepared.id)
            reloadConnections(prepared.id)
        }

        mainTabPane.tabs.add(rdpTab.tab)
        mainTabPane.selectionModel.select(rdpTab.tab)
        rdpTab.start(stage)
        setStatus("Abriendo '${prepared.nombre}' en pestaña (${target.server}:${target.port})...")
    }

    private fun launchExternal(connection: Connection) {
        when (val result = launchService.launch(connection)) {
            is LaunchResult.Success -> {
                reloadConnections(connection.id)
                setStatus("Sesión iniciada para '${connection.nombre}' (${result.command.joinToString(" ")}).")
            }
            is LaunchResult.Failure -> {
                setStatus(result.message)
                Alert(Alert.AlertType.WARNING).apply {
                    title = "No se pudo abrir la conexión"
                    headerText = connection.nombre
                    contentText = result.message
                    initOwner(connectionsTable.scene.window)
                }.showAndWait()
            }
        }
    }

    private fun copyField(value: String, label: String) {
        if (FormatUtils.copyToClipboard(value)) {
            setStatus("$label copiado al portapapeles.")
        } else {
            setStatus("No hay $label configurado para copiar.")
        }
    }

    private fun setStatus(message: String) {
        statusLabel.text = message
    }

    private fun timestampSuffix(): String =
        LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
}
