package org.geko.gekoremote

import javafx.application.Application

/**
 * Punto de entrada principal para la aplicación de escritorio.
 */
object Main {
    @JvmStatic
    fun main(args: Array<String>) {
        Application.launch(GekoRemoteApplication::class.java, *args)
    }
}
