# Variante Online Opcional (`buildType = "online"`)

GenericDoc separa estrictamente la compilación **offline (F-Droid)** de la variante opcional **online** mediante `buildTypes` en `app/build.gradle.kts`, manteniendo una única base de código:

| Variante | `applicationId` | Permiso `INTERNET` | Implementación `OnlineServices` | Destino |
| :--- | :--- | :--- | :--- | :--- |
| `release` (por defecto) | `com.genericdoc.app` | Ausente (verificado en build) | `OfflineOnlineServices` + `OfflineUpdateService` (sin clases de red) | F-Droid y compilación estándar |
| `debug` | `com.genericdoc.app` | Ausente | `OfflineOnlineServices` + `OfflineUpdateService` + Diagnóstico Spike | Desarrollo local |
| `online` | `com.genericdoc.app.online` | Declarado en `src/online/AndroidManifest.xml` | `HttpOnlineServices` + `GitHubUpdateService` (`src/online/java/`) | Uso opcional auto-hospedado |

## Alcance de la variante `online`

La variante `online` habilita únicamente dos funciones opcionales separadas en **Ajustes**:
1. **Mejorar en línea** sobre una página individual cuando el usuario la activa y configura su propia URL HTTPS.
2. **Actualizaciones** (comprobación opcional de lanzamientos en GitHub para la variante `online`).

El reconocimiento OCR funciona siempre sin conexión con español e inglés incluidos.

### Reglas de privacidad
1. La app inicia por defecto en **Modo Offline** (`AppOperationMode.OFFLINE`), seleccionable por el usuario desde **Biblioteca** y **Ajustes → Conexión**. En modo Offline se cancela y bloquea cualquier conexión saliente incluso en la variante `online`.
2. Los interruptores **Mejorar en línea** y **Buscar actualizaciones al abrir la app** en **Ajustes** están **apagados por defecto**.
3. Al activar **Mejorar en línea** se muestra el aviso dentro de la app:
   `"Si lo activas, la app usará internet solo cuando pulses Mejorar en línea sobre una página."`
4. Mientras haya una petición en curso, se muestra el indicador ámbar **"Conexión activa"** y botón **"Cancelar"**.
5. **Sin servidor por defecto ni telemetría:** no se envía nada salvo que el usuario seleccione **Modo Online** (en la variante `online`) e introduzca una URL `https://...` propia para mejorar páginas o pulse/active la búsqueda de actualizaciones.

## Comprobación de actualizaciones (`GitHubUpdateService`)

- **Endpoint fijo:** `GET https://api.github.com/repos/EduDominguezR/genericdoc/releases/latest` con cabecera `Accept: application/vnd.github+json` (sin tokens ni telemetría; tiempos de espera: 15 s conexión, 30 s lectura).
- **Host allowlist y redirecciones:** solo se acepta `https://` hacia `api.github.com`, `github.com` y `objects.githubusercontent.com` (incluidas redirecciones HTTP).
- **Comparación semántica:** ignora borradores (`draft`) y pre-lanzamientos (`prerelease`), y compara `tag_name` contra `BuildConfig.VERSION_NAME` quitando el sufijo `-online` y el prefijo `v`.
- **Convención de nombres de artefactos (GitHub Releases):**
  - Variante offline: `GenericDoc-<versión>-<abi>.apk` (p. ej. `GenericDoc-1.1-arm64-v8a.apk`, `GenericDoc-1.1-armeabi-v7a.apk`, `GenericDoc-1.1-universal.apk`) — **ignorados** por el actualizador online.
  - Variante online: `GenericDoc-online-<versión>-<abi>.apk` — el selector elige la primera ABI compatible de `Build.SUPPORTED_ABIS` y usa `universal` como respaldo.
  - Verificación de integridad: `SHA256SUMS` (y campo `digest` del asset en la API de GitHub).
- **Descarga y verificación directa:** al pulsar **Descargar**, `GitHubUpdateService.downloadUpdate` descarga el APK desde el enlace HTTPS permitido (siguiendo solo redirecciones hacia los hosts permitidos), verifica el hash SHA-256 antes de conservarlo y guarda el archivo verificado en `Descargas/GenericDoc/` (con opción de **Compartir APK**; no solicita `REQUEST_INSTALL_PACKAGES`).

## Contrato mínimo del servidor de mejora de página

### Petición (`POST <customEnhanceUrl>`)
- **Método:** `POST`
- **Protocolo:** `HTTPS` obligatorio (`https://...`)
- **Cabeceras:**
  - `Content-Type: image/jpeg`
  - `Accept: image/jpeg, image/png`
  - `X-GenericDoc-Exif: stripped`
- **Cuerpo:** bytes JPEG de **una sola página**, recodificada localmente y filtrada con `JpegMetadataSanitizer` para garantizar ausencia de metadatos EXIF/XMP.

### Respuesta
- **Éxito (`200 OK`):**
  - `Content-Type: image/jpeg` o `image/png`
  - Cuerpo: bytes de la imagen mejorada decodificable por `BitmapFactory.decodeByteArray`.
- **Error (`4xx` / `5xx`) o tiempo de espera agotado (>30 s):**
  - La app muestra el código de error y **conserva intacto el resultado local** de la página sin perder trabajo del usuario.

## Comandos de compilación y verificación

```bash
# Compilar versión offline F-Droid (sin INTERNET ni clases HTTP)
./gradlew :app:processReleaseManifest :app:assembleRelease
! grep -q "android.permission.INTERNET" app/build/intermediates/merged_manifests/release/processReleaseManifest/AndroidManifest.xml

# Compilar y probar versión online opcional
./gradlew :app:testOnlineUnitTest :app:assembleOnline
```
