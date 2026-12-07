package org.geko.gekoremote.util

import javafx.scene.image.Image
import javafx.stage.Stage

/**
 * Carga y aplica los iconos multi-resolución de GekoRemote en las ventanas JavaFX.
 */
object AppIcons {
    private val iconPaths = listOf(
        "/org/geko/gekoremote/icons/app-icon-32.png",
        "/org/geko/gekoremote/icons/app-icon-64.png",
        "/org/geko/gekoremote/icons/app-icon.png"
    )

    fun loadImages(): List<Image> =
        iconPaths.mapNotNull { path ->
            AppIcons::class.java.getResourceAsStream(path)?.use { stream ->
                Image(stream)
            }
        }

    fun applyTo(stage: Stage) {
        val images = loadImages()
        if (images.isNotEmpty()) {
            stage.icons.setAll(images)
        }
    }
}
