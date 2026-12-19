# Modo Offline / Online en GenericDoc

GenericDoc es **una sola aplicación** (`com.genericdoc.app`, un único APK por arquitectura). El usuario elige en el primer arranque (y puede cambiar en cualquier momento desde **Biblioteca** o **Ajustes**) entre:

| Modo | Comportamiento de red | Estado por defecto |
| :--- | :--- | :--- |
| **Sin conexión (`OFFLINE`)** | Cero peticiones salientes (bloqueadas por `NetworkGate`). Sin comprobaciones al iniciar ni en segundo plano. | **Sí (por defecto)** |
| **Con conexión (`ONLINE`)** | Permite únicamente comprobar/descargar actualizaciones desde GitHub Releases y, si el usuario activa *Mejorar en línea*, enviar una sola página por HTTPS a **su propio servidor**. | No |

## Permisos y seguridad de red

- **`INTERNET`:** GenericDoc funciona sin conexión por defecto y no realiza conexiones en modo Offline. Declara el permiso de Internet solo para ofrecer, si tú lo activas, la comprobación de actualizaciones y la mejora en línea con tu propio servidor. Todas las conexiones pasan obligatoriamente por `com.genericdoc.app.net.NetworkGate`, que lanza `OfflineModeException` en modo Offline. Una prueba unitaria (`NetworkGateSecurityTest`) verifica que nadie más llame directamente a `openConnection(` o `URL(...).openStream`.
- **`REQUEST_INSTALL_PACKAGES`:** usado exclusivamente para lanzar el instalador de Android con el APK descargado desde GitHub Releases después de verificar su integridad y firma.
- **Solo HTTPS:** `res/xml/network_security_config.xml` define `cleartextTrafficPermitted="false"` y el manifiesto fija `android:usesCleartextTraffic="false"`.
- **Nota de distribución:** Este proyecto se distribuye directamente desde GitHub Releases. Antes de publicar en tiendas de aplicaciones de terceros, revisa sus políticas vigentes sobre auto-actualizadores y el permiso `REQUEST_INSTALL_PACKAGES`.

## Reglas de privacidad

1. La app inicia por defecto en **Modo Offline** (`AppOperationMode.OFFLINE`).
2. Tras completar el tutorial en el primer arranque, se muestra un diálogo de elección única: *"¿Cómo quieres usar GenericDoc?"* con **Sin conexión (recomendado)** y **Con conexión**.
3. Dentro de **Modo Online**, los interruptores **"Buscar actualizaciones al abrir la app"** y **"Mejorar en línea"** empiezan **apagados por defecto** y son independientes.
4. Al cambiar a **Modo Offline**, se cancelan de inmediato las comprobaciones, descargas y mejoras en línea activas.
5. Mientras haya una petición en curso, se muestra el indicador ámbar **"Conexión activa"** y botón **"Cancelar"**.

## Actualizador directo (`GitHubUpdateService` + `ApkUpdateVerifier`)

- **Endpoint fijo:** `GET https://api.github.com/repos/EduDominguezR/genericdoc/releases/latest` con cabecera `Accept: application/vnd.github+json` (sin tokens ni telemetría; tiempos de espera: 15 s conexión, 30 s lectura).
- **Límite de frecuencia:** la comprobación automática al abrir se ejecuta como máximo **una vez cada 12 horas** (`lastUpdateCheckAt` en DataStore). La comprobación manual no tiene límite. Ante HTTP `403`/`429`, muestra un mensaje y no reintenta automáticamente.
- **Host allowlist y redirecciones:** solo se acepta `https://` hacia `api.github.com`, `github.com` y `objects.githubusercontent.com`.
- **Convención de artefactos:** `GenericDoc-<versión>-<abi>.apk` (p. ej. `GenericDoc-1.1-arm64-v8a.apk`, `GenericDoc-1.1-armeabi-v7a.apk`, `GenericDoc-1.1-universal.apk`) y `SHA256SUMS`.
- **Descarga y verificación antes de instalar:**
  1. Descarga por streaming (HTTPS + SHA-256 obligatorio) únicamente a `cacheDir/updates` (nunca se guarda en `Descargas/` ni MediaStore).
  2. Verifica con `PackageManager.getPackageArchiveInfo` (`GET_SIGNING_CERTIFICATES` en API 28+, `GET_SIGNATURES` en API 24–27): mismo `packageName`, mismo certificado de firma y `versionCode` estrictamente superior. Si algo falla, elimina el APK y muestra el motivo.
  3. Comprueba `canRequestPackageInstalls()` (API 26+); si falta el permiso, explica por qué y abre los ajustes de instalación para este paquete, reanudando automáticamente al volver sin volver a descargar.
  4. Lanza `Intent.ACTION_VIEW` con MIME `application/vnd.android.package-archive`, URI de `FileProvider` y `FLAG_GRANT_READ_URI_PERMISSION`.
  5. Elimina los APK temporales de `cacheDir/updates` al iniciar la app y tras lanzar el instalador.

## Contrato mínimo del servidor de mejora de página

- **Petición:** `POST <customEnhanceUrl>` sobre **HTTPS** obligatorio.
- **Cabeceras:** `Content-Type: image/jpeg`, `Accept: image/jpeg, image/png`, `X-GenericDoc-Exif: stripped`.
- **Cuerpo:** bytes JPEG de **una sola página**, sin metadatos EXIF/XMP.
- **Respuesta `200 OK`:** bytes JPEG/PNG decodificables por `BitmapFactory.decodeByteArray`. Ante error o tiempo agotado, se conserva intacto el resultado local.

## Comandos útiles

```bash
./gradlew :app:testDebugUnitTest :app:processReleaseManifest
```
