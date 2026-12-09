# Administrador de Conexiones Remotas (GekoRemote)

## Objetivo

Desarrollar una aplicación de escritorio en **Kotlin (JVM 21) + JavaFX 21 +
SQLite** para administrar conexiones remotas (`RDP`, `SSH`, `PuTTY`, `VNC`,
`SQL Server`, `Carpetas compartidas`, `URLs de administración`) desde
una única interfaz moderna.

## Tecnologías

-   Kotlin `2.1.20` (JVM target `21`)
-   JavaFX `21.0.6` (`javafx-controls`, `javafx-fxml`)
-   AtlantaFX `2.1.0` (`atlantafx-base`, temas `PrimerDark` y `PrimerLight`)
-   Maven (`mvnw` + `javafx-maven-plugin`)
-   SQLite + JDBC (`org.xerial:sqlite-jdbc` `3.54.1.0`)
-   DPAPI (Windows) vía JNA (`net.java.dev.jna:jna-platform` `5.19.1`) para proteger credenciales
-   JUnit Jupiter `5.12.1` para pruebas unitarias y de humo

## Arquitectura

``` text
UI (JavaFX + FXML + AtlantaFX)
    │
Controladores (MVC)
    ├── MainController
    ├── ConnectionFormController
    ├── SettingsController
    └── EmbeddedRdpTab (pestañas RDP embebidas vía GekoRdpHost.exe)
    │
Servicios
    ├── ConnectionService (CRUD, validaciones, búsqueda en tiempo real)
    ├── LaunchService (RDP externo, SSH, PuTTY, VNC, SQL Server, UNC, URL Admin)
    ├── RdpHostManager (extracción/resolución de host nativo MsTscAx)
    ├── RdpFileService (importación/generación de .rdp en ConexionRemota)
    ├── ImportService (importación masiva de archivos y carpetas .rdp)
    ├── ExportService (exportación JSON y respaldo consistente SQLite)
    ├── PingService (monitoreo ICMP y verificación de puerto TCP, ej. 3389)
    └── CryptoService / DpapiCryptoService (cifrado DPAPI)
    │
Repositorio SQLite
    ├── DatabaseManager (~/.gekoremote/gekoremote.db)
    ├── SqliteConnectionRepository
    └── SettingsRepository (tabla configuracion)
```

## Base de datos

Ubicación por defecto: `%USERPROFILE%\.gekoremote\gekoremote.db`

### Tabla: `conexiones`

  Campo                 Tipo              Notas
  --------------------- ----------------- ------------------------------------------
  id                    INTEGER PK        Autoincremental
  nombre                TEXT              Obligatorio
  cliente               TEXT              Organización en barra lateral
  grupo                 TEXT              Subgrupo / ambiente
  ip                    TEXT              Host, IP, ruta UNC o URL
  puerto                INTEGER           Por defecto según tipo (`3389`, `22`, `5900`, `1433`, `445`, `443`)
  tipo                  TEXT              `RDP`, `SSH`, `PUTTY`, `VNC`, `SQL_SERVER`, `SHARED_FOLDER`, `ADMIN_URL`, `OTHER`
  usuario               TEXT              Usuario de acceso
  password              TEXT (cifrada)    Prefijo `dpapi:` cifrado con Windows DPAPI
  ruta_rdp              TEXT              Ruta a `.rdp` manual o autogenerado
  descripcion           TEXT              Notas de acceso
  favorito              BOOLEAN           `0` / `1` en SQLite
  ultima_conexion       DATETIME          ISO-8601 (`LocalDateTime`)
  cantidad_conexiones   INTEGER           Contador de inicios de sesión
  color                 TEXT              Color hex identificador (`#2F81F7`)
  icono                 TEXT              Identificador de icono
  tags                  TEXT              Etiquetas separadas por comas

### Tabla: `configuracion`

  Campo   Tipo       Notas
  ------- ---------- --------------------------------------------------
  clave   TEXT PK    `dark_theme`, `ping_before_connect`, rutas de clientes
  valor   TEXT       Preferencia persistida entre reinicios

## Funcionalidades

### Implementadas (Fases 1, 2 y 3)

-   **CRUD completo de conexiones** en modal dedicado con validación de campos y selector de color.
-   **Búsqueda en tiempo real** multi-token por nombre, cliente, grupo, IP, puerto, tipo, usuario, tags y descripción.
-   **Organización por cliente, favoritos e historial reciente** en barra lateral con conteo dinámico (`Todas`, `Favoritos`, `Historial`, clientes).
-   **Importación individual y masiva de `.rdp`**:
    -   En el formulario, al seleccionar un `.rdp` (UTF-8 o UTF-16LE), extrae automáticamente nombre, IP/host, puerto, usuario y contraseña DPAPI.
    -   Desde **Herramientas**, permite importar carpetas completas o múltiples archivos `.rdp`, omitiendo duplicados y asignando cliente por defecto.
-   **Generación automática de archivos `.rdp`** en `C:\Users\<usuario>\Documents\ConexionRemota` cuando no se selecciona un `.rdp` existente:
    -   Se crea automáticamente **al conectarse** como `<Cliente> - <Nombre>.rdp` (o `<Nombre>.rdp`), incluyendo dirección, puerto, usuario y `password 51:b:` DPAPI.
    -   Sincroniza ediciones posteriores si el archivo ya existe y lo recrea si fue eliminado del disco.
-   **Exportación y respaldo** desde **Herramientas**:
    -   Exportar a **JSON** (con opción recomendada de omitir contraseñas o incluirlas).
    -   Respaldar base **SQLite (`.db`)** mediante `VACUUM INTO`.
-   **Sesiones RDP embebidas en pestañas (`TabPane`):**
    -   Al conectar una sesión **RDP**, se abre dentro de una pestaña de la misma ventana usando `GekoRdpHost.exe` (`MsTscAx` nativo de Windows acoplado vía JNA `Win32WindowHelper`), con barra de acciones (`Reconectar`, `Capturar` PNG en `Documentos\ConexionRemota\Capturas`, `Ventana externa`) y escalado `SmartSizing`.
    -   Mantiene la opción **Abrir en ventana externa (`mstsc`)** en el menú contextual.
-   **Integraciones de apertura (`LaunchService`)**:
    -   `RDP` (`mstsc.exe`), `SSH` (`ssh.exe` en consola), `PuTTY` (`putty.exe`), `VNC` (`vncviewer.exe`), `SQL Server` (`ssms.exe`), `Carpetas compartidas` (`explorer.exe \\host\recurso`) y `URLs de administración` (navegador predeterminado).
    -   Rutas de clientes externos configurables en **Herramientas → Configuración de clientes...**.
-   **Monitoreo (`PingService`)**:
    -   Botón **Ping** en el detalle, menú contextual y verificación masiva de visibles en **Herramientas**, mostrando latencia y estado del puerto TCP (ej. `3389`) en la tabla.
    -   Opción de **Ping previo antes de conectar** con aviso si el puerto o host no responde.
-   **Registro de uso y credenciales**: actualiza `ultima_conexion` y `cantidad_conexiones`, protege contraseñas con DPAPI, permite ver/ocultar y copiar IP, usuario y contraseña.
-   **Temas claro y oscuro** (`PrimerDark` / `PrimerLight` de AtlantaFX) persistidos en SQLite.
-   **Icono de aplicación** multi-resolución (`32x32`, `64x64`, `256x256` `.png` y `.ico`) aplicado a ventanas y cabecera.

### Pendientes (Fase 4)

-   Sincronización en la nube.
-   Autenticación de usuario en la app.
-   Inventario de equipos.

## Flujo actual

1.  El usuario abre la aplicación (con su último tema claro/oscuro guardado).
2.  Filtra por cliente, favoritos, historial reciente o busca en tiempo real.
3.  Puede importar `.rdp` existentes, crear conexiones nuevas o probar conectividad (ping + puerto TCP).
4.  Al hacer doble clic, pulsar `Enter` o **Conectar**, la app verifica disponibilidad (si está activado), genera el `.rdp` en `ConexionRemota` si hace falta y abre el cliente correspondiente.
5.  Se registra la fecha en `ultima_conexion` y se incrementa `cantidad_conexiones`.

## Estructura actual del proyecto

``` text
src/
 ├── main/
 │    ├── kotlin/
 │    │    ├── module-info.java
 │    │    └── org/geko/gekoremote/
 │    │         ├── model/
 │    │         │    ├── AppSettings.kt
 │    │         │    ├── Connection.kt
 │    │         │    └── ConnectionType.kt
 │    │         ├── repository/
 │    │         │    ├── ConnectionRepository.kt
 │    │         │    ├── DatabaseManager.kt
 │    │         │    ├── SettingsRepository.kt
 │    │         │    └── SqliteConnectionRepository.kt
 │    │         ├── service/
 │    │         │    ├── ConnectionService.kt
 │    │         │    ├── CryptoService.kt
 │    │         │    ├── ExportService.kt
 │    │         │    ├── ImportService.kt
 │    │         │    ├── LaunchService.kt
 │    │         │    ├── PingService.kt
 │    │         │    ├── RdpFileService.kt
 │    │         │    └── RdpHostManager.kt
 │    │         ├── controller/
 │    │         │    ├── ConnectionFormController.kt
 │    │         │    ├── EmbeddedRdpTab.kt
 │    │         │    ├── MainController.kt
 │    │         │    └── SettingsController.kt
 │    │         ├── util/
 │    │         │    ├── AppIcons.kt
 │    │         │    ├── FormatUtils.kt
 │    │         │    └── Win32WindowHelper.kt
 │    │         ├── GekoRemoteApplication.kt
 │    │         └── Main.kt
 │    └── resources/org/geko/gekoremote/
 │         ├── icons/
 │         │    ├── app-icon.ico
 │         │    ├── app-icon.png
 │         │    ├── app-icon-32.png
 │         │    └── app-icon-64.png
 │         ├── native/
 │         │    └── GekoRdpHost.exe
 │         └── view/
 │              ├── app.css
 │              ├── connection-form.fxml
 │              ├── main-view.fxml
 │              └── settings-dialog.fxml
 └── test/kotlin/org/geko/gekoremote/
      ├── repository/SqliteConnectionRepositoryTest.kt
      ├── service/ConnectionServiceTest.kt
      ├── service/LaunchServiceTest.kt
      ├── service/Phase2And3ServicesTest.kt
      ├── service/RdpFileServiceTest.kt
      ├── service/RdpHostManagerTest.kt
      └── UiSmokeTest.kt
```

## Ejecución y pruebas

``` powershell
# Ejecutar pruebas unitarias y de humo UI (20 pruebas)
.\mvnw.cmd -o clean test

# Ejecutar la aplicación de escritorio
.\mvnw.cmd javafx:run
```

## Roadmap

### Fase 1 (Completada)

-   [x] CRUD de conexiones.
-   [x] SQLite + cifrado DPAPI en credenciales.
-   [x] Búsqueda en tiempo real y organización por cliente.
-   [x] Apertura de conexiones RDP (`mstsc.exe`) y registro de uso.
-   [x] Generación automática de archivos `.rdp` en `Documents\ConexionRemota` al conectarse.
-   [x] Icono de aplicación.
-   [x] Suite de pruebas automatizadas.

### Fase 2 (Completada)

-   [x] Favoritos (marcado y filtro rápido en barra lateral).
-   [x] Copiar IP, usuario y contraseña al portapapeles.
-   [x] Vista dedicada de historial de conexiones recientes.
-   [x] Importación automática / masiva de archivos `.rdp` existentes (individual y por carpeta).
-   [x] Exportar a JSON y respaldar SQLite (`.db`).

### Fase 3 (Completada)

-   [x] Soporte de lanzamiento para SSH, VNC y PuTTY.
-   [x] Integraciones adicionales: SQL Server, carpetas compartidas y URLs de administración.
-   [x] Monitoreo previo (ping ICMP y verificación de puerto TCP `3389` / configurable).
-   [x] Temas claro/oscuro persistidos en SQLite y configuración de clientes externos.

### Fase 4 (Pendiente)

-   [ ] Sincronización en la nube.
-   [ ] Autenticación.
-   [ ] Inventario de equipos.

## Registro de cambios

-   **2026-12-05 — Fases 1, 2 y 3 completadas:**
    -   Base en Kotlin (JVM 21) + JavaFX 21 + AtlantaFX (`PrimerDark` / `PrimerLight`) + SQLite + DPAPI (`JNA`).
    -   Importación y generación automática de `.rdp` en `C:\Users\<usuario>\Documents\ConexionRemota` al conectarse (`RdpFileService`).
    -   Iconos multi-resolución (`.png` y `.ico`) integrados en ventanas y cabecera (`AppIcons`).
    -   Historial reciente, importación masiva de carpetas/archivos `.rdp` (`ImportService`) y exportación JSON / respaldo SQLite (`ExportService`).
    -   Integraciones para `SSH`, `PuTTY`, `VNC`, `SQL Server`, `Carpetas compartidas` y `URLs de administración` (`LaunchService`), más diálogo de configuración persistida (`SettingsRepository` / `SettingsController`).
    -   Monitoreo asíncrono de ping y puertos TCP con verificación previa opcional al conectar (`PingService`).
-   **2026-12-07 — RDP embebido en pestañas:**
    -   Implementación de sesiones **RDP embebidas en pestañas** (`TabPane`) mediante `native/GekoRdpHost/Program.cs` (`GekoRdpHost.exe` con `MsTscAx` nativo compilado con `.NET Framework csc.exe`) + `Win32WindowHelper` (`JNA`) + `RdpHostManager` + `EmbeddedRdpTab` (con captura de pantalla a PNG, reconexión y paso a ventana externa).
    -   20 pruebas automatizadas pasando (`20/20`) tras compilación limpia.
