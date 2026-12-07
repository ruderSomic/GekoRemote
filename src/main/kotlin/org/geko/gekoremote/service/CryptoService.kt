package org.geko.gekoremote.service

import com.sun.jna.Platform
import com.sun.jna.platform.win32.Crypt32Util
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Contrato para proteger y recuperar credenciales almacenadas en SQLite.
 */
interface CryptoService {
    fun encrypt(plainText: String): String
    fun decrypt(cipherText: String): String
}

/**
 * Implementación usando Windows DPAPI (`CryptProtectData` / `CryptUnprotectData`)
 * vinculada al usuario actual de Windows.
 */
class DpapiCryptoService : CryptoService {

    override fun encrypt(plainText: String): String {
        if (plainText.isEmpty()) return ""
        val bytes = plainText.toByteArray(StandardCharsets.UTF_8)
        val protectedBytes = if (Platform.isWindows()) {
            Crypt32Util.cryptProtectData(bytes)
        } else {
            bytes
        }
        val prefix = if (Platform.isWindows()) DPAPI_PREFIX else PLAIN_PREFIX
        return prefix + Base64.getEncoder().encodeToString(protectedBytes)
    }

    override fun decrypt(cipherText: String): String {
        if (cipherText.isEmpty()) return ""
        return when {
            cipherText.startsWith(DPAPI_PREFIX) -> {
                if (!Platform.isWindows()) return ""
                runCatching {
                    val encoded = cipherText.removePrefix(DPAPI_PREFIX)
                    val protectedBytes = Base64.getDecoder().decode(encoded)
                    val plainBytes = Crypt32Util.cryptUnprotectData(protectedBytes)
                    String(plainBytes, StandardCharsets.UTF_8)
                }.getOrDefault("")
            }
            cipherText.startsWith(PLAIN_PREFIX) -> {
                runCatching {
                    val encoded = cipherText.removePrefix(PLAIN_PREFIX)
                    String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8)
                }.getOrDefault("")
            }
            else -> cipherText
        }
    }

    companion object {
        private const val DPAPI_PREFIX = "dpapi:"
        private const val PLAIN_PREFIX = "b64:"
    }
}
