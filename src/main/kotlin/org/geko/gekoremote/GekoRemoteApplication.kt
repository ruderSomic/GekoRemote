package org.geko.gekoremote

import atlantafx.base.theme.PrimerDark
import atlantafx.base.theme.PrimerLight
import javafx.application.Application
import javafx.fxml.FXMLLoader
import javafx.scene.Parent
import javafx.scene.Scene
import javafx.stage.Stage
import org.geko.gekoremote.controller.MainController
import org.geko.gekoremote.repository.DatabaseManager
import org.geko.gekoremote.repository.SettingsRepository
import org.geko.gekoremote.repository.SqliteConnectionRepository
import org.geko.gekoremote.service.ConnectionService
import org.geko.gekoremote.service.DpapiCryptoService
import org.geko.gekoremote.service.ExportService
import org.geko.gekoremote.service.ImportService
import org.geko.gekoremote.service.LaunchService
import org.geko.gekoremote.service.PingService
import org.geko.gekoremote.service.RdpFileService
import org.geko.gekoremote.service.RdpHostManager
import org.geko.gekoremote.util.AppIcons

/**
 * Aplicación JavaFX principal de GekoRemote.
 */
class GekoRemoteApplication : Application() {

    override fun start(stage: Stage) {
        val databaseManager = DatabaseManager()
        val settingsRepository = SettingsRepository(databaseManager)
        val initialSettings = settingsRepository.load()

        val theme = if (initialSettings.darkTheme) {
            PrimerDark().userAgentStylesheet
        } else {
            PrimerLight().userAgentStylesheet
        }
        setUserAgentStylesheet(theme)
        AppIcons.applyTo(stage)

        val cryptoService = DpapiCryptoService()
        val repository = SqliteConnectionRepository(databaseManager, cryptoService)
        val rdpFileService = RdpFileService()
        val connectionService = ConnectionService(repository, rdpFileService)
        val launchService = LaunchService(
            connectionService = connectionService,
            settingsProvider = { settingsRepository.load() }
        )
        val importService = ImportService(connectionService, rdpFileService)
        val exportService = ExportService(databaseManager)
        val pingService = PingService(rdpFileService)
        val rdpHostManager = RdpHostManager(rdpFileService = rdpFileService)

        val loader = FXMLLoader(
            GekoRemoteApplication::class.java.getResource("/org/geko/gekoremote/view/main-view.fxml")
        )
        val root: Parent = loader.load()
        val controller = loader.getController<MainController>()
        controller.initServices(
            connectionService = connectionService,
            launchService = launchService,
            importService = importService,
            exportService = exportService,
            pingService = pingService,
            rdpHostManager = rdpHostManager,
            settingsRepository = settingsRepository,
            initialSettings = initialSettings
        )

        val scene = Scene(root, 1220.0, 760.0)
        GekoRemoteApplication::class.java.getResource("/org/geko/gekoremote/view/app.css")
            ?.toExternalForm()
            ?.let { scene.stylesheets.add(it) }

        stage.title = "GekoRemote - Administrador de Conexiones Remotas"
        stage.minWidth = 960.0
        stage.minHeight = 600.0
        stage.setOnCloseRequest { controller.shutdownAllSessions() }
        stage.scene = scene
        stage.show()
    }
}
