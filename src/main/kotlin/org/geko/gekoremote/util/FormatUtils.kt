package org.geko.gekoremote.util

import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Utilidades de formato y portapapeles para la interfaz JavaFX.
 */
object FormatUtils {
    private val dateTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

    fun formatDateTime(dateTime: LocalDateTime?): String =
        dateTime?.format(dateTimeFormatter) ?: "Nunca"

    fun copyToClipboard(value: String): Boolean {
        if (value.isBlank()) return false
        val content = ClipboardContent().apply { putString(value) }
        return Clipboard.getSystemClipboard().setContent(content)
    }
}
