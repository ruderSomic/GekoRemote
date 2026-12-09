package org.geko.gekoremote.util

import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.POINT
import com.sun.jna.platform.win32.WinUser.WNDENUMPROC
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import javafx.scene.layout.Region
import javafx.stage.Stage
import kotlin.math.roundToInt

data class ClientBounds(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)

private interface ExtraUser32 : StdCallLibrary {
    fun ScreenToClient(hWnd: HWND, lpPoint: POINT): Boolean

    companion object {
        val INSTANCE: ExtraUser32 = Native.load("user32", ExtraUser32::class.java, W32APIOptions.DEFAULT_OPTIONS)
    }
}

/**
 * Utilidades Win32 vía JNA para obtener el HWND de un Stage JavaFX y calcular
 * coordenadas de cliente exactas en píxeles físicos para alojar controles nativos.
 */
object Win32WindowHelper {

    fun findStageHwnd(stage: Stage): Long? {
        if (!Platform.isWindows()) return null
        val currentPid = Kernel32.INSTANCE.GetCurrentProcessId()
        val expectedTitle = stage.title.orEmpty()
        var matchedHwnd: HWND? = null
        var fallbackHwnd: HWND? = null

        User32.INSTANCE.EnumWindows(WNDENUMPROC { hwnd, _ ->
            if (!User32.INSTANCE.IsWindowVisible(hwnd)) return@WNDENUMPROC true
            val pidRef = IntByReference()
            User32.INSTANCE.GetWindowThreadProcessId(hwnd, pidRef)
            if (pidRef.value != currentPid) return@WNDENUMPROC true

            val buffer = CharArray(512)
            val len = User32.INSTANCE.GetWindowText(hwnd, buffer, buffer.size)
            val title = if (len > 0) String(buffer, 0, len) else ""
            if (expectedTitle.isNotBlank() && title == expectedTitle) {
                matchedHwnd = hwnd
                return@WNDENUMPROC false
            }
            if (fallbackHwnd == null && title.isNotBlank()) {
                fallbackHwnd = hwnd
            }
            true
        }, Pointer.NULL)

        val chosen = matchedHwnd ?: fallbackHwnd ?: return null
        return Pointer.nativeValue(chosen.pointer)
    }

    fun computeClientBounds(region: Region, stageHwndValue: Long): ClientBounds? {
        if (!Platform.isWindows()) return null
        val scene = region.scene ?: return null
        val window = scene.window ?: return null
        if (region.width <= 1.0 || region.height <= 1.0) return null

        val screenOrigin = region.localToScreen(0.0, 0.0) ?: return null
        val scaleX = window.outputScaleX.takeIf { it > 0.0 } ?: 1.0
        val scaleY = window.outputScaleY.takeIf { it > 0.0 } ?: 1.0

        val pt = POINT(
            (screenOrigin.x * scaleX).roundToInt(),
            (screenOrigin.y * scaleY).roundToInt()
        )
        val stageHwnd = HWND(Pointer.createConstant(stageHwndValue))
        ExtraUser32.INSTANCE.ScreenToClient(stageHwnd, pt)

        return ClientBounds(
            x = pt.x,
            y = pt.y,
            width = (region.width * scaleX).roundToInt().coerceAtLeast(100),
            height = (region.height * scaleY).roundToInt().coerceAtLeast(100)
        )
    }
}
