package org.geko.gekoremote

import atlantafx.base.theme.PrimerDark
import javafx.application.Application
import javafx.application.Platform
import javafx.fxml.FXMLLoader
import javafx.scene.Parent
import org.geko.gekoremote.controller.ConnectionFormController
import org.geko.gekoremote.controller.MainController
import org.geko.gekoremote.controller.SettingsController
import org.geko.gekoremote.model.AppSettings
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
import org.geko.gekoremote.util.AppIcons
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class UiSmokeTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `vistas FXML y controladores con AtlantaFX cargan sin errores`() {
        val error = AtomicReference<Throwable?>()
        val latch = CountDownLatch(1)

        val initToolkit = Runnable {
            try {
                Application.setUserAgentStylesheet(PrimerDark().userAgentStylesheet)

                val icons = AppIcons.loadImages()
                assertEquals(3, icons.size)

                val db = DatabaseManager("jdbc:sqlite:${tempDir.resolve("ui-smoke.db")}")
                val settingsRepo = SettingsRepository(db)
                val rdpService = RdpFileService(tempDir.resolve("ConexionRemota"))
                val service = ConnectionService(SqliteConnectionRepository(db, DpapiCryptoService()), rdpService)
                val launchService = LaunchService(service)
                val importService = ImportService(service, rdpService)
                val exportService = ExportService(db)
                val pingService = PingService(rdpService)

                val mainLoader = FXMLLoader(
                    GekoRemoteApplication::class.java.getResource("/org/geko/gekoremote/view/main-view.fxml")
                )
                val mainRoot: Parent = mainLoader.load()
                assertNotNull(mainRoot)
                val mainController = mainLoader.getController<MainController>()
                mainController.initServices(
                    connectionService = service,
                    launchService = launchService,
                    importService = importService,
                    exportService = exportService,
                    pingService = pingService,
                    settingsRepository = settingsRepo,
                    initialSettings = AppSettings()
                )

                val formLoader = FXMLLoader(
                    GekoRemoteApplication::class.java.getResource("/org/geko/gekoremote/view/connection-form.fxml")
                )
                val formRoot: Parent = formLoader.load()
                assertNotNull(formRoot)
                val formController = formLoader.getController<ConnectionFormController>()
                formController.initData(service, null)

                val settingsLoader = FXMLLoader(
                    GekoRemoteApplication::class.java.getResource("/org/geko/gekoremote/view/settings-dialog.fxml")
                )
                val settingsRoot: Parent = settingsLoader.load()
                assertNotNull(settingsRoot)
                val settingsController = settingsLoader.getController<SettingsController>()
                settingsController.initData(settingsRepo, AppSettings())
            } catch (t: Throwable) {
                error.set(t)
            } finally {
                latch.countDown()
            }
        }

        try {
            Platform.startup(initToolkit)
        } catch (_: IllegalStateException) {
            Platform.runLater(initToolkit)
        }

        latch.await(15, TimeUnit.SECONDS)
        error.get()?.let { throw it }
    }
}
