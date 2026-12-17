# Variante Online Opcional (`buildType = "online"`)

GenericDoc separa estrictamente la compilación **offline (F-Droid)** de la variante opcional **online** mediante `buildTypes` en `app/build.gradle.kts`, manteniendo una única base de código:

| Variante | `applicationId` | Permiso `INTERNET` | Implementación `OnlineServices` | Destino |
| :--- | :--- | :--- | :--- | :--- |
| `release` (por defecto) | `com.genericdoc.app` | Ausente (verificado en build) | `OfflineOnlineServices` (sin clases de red) | F-Droid y compilación estándar |
| `debug` | `com.genericdoc.app` | Ausente | `OfflineOnlineServices` + Diagnóstico Spike | Desarrollo local |
| `online` | `com.genericdoc.app.online` | Declarado en `src/online/AndroidManifest.xml` | `HttpOnlineServices` (`src/online/java/`) | Uso opcional auto-hospedado |

## Alcance de la variante `online`

La variante `online` **únicamente** habilita la función opcional **Mejorar en línea** sobre una página individual cuando el usuario la activa y configura su propia URL HTTPS. El reconocimiento OCR funciona siempre sin conexión con español e inglés incluidos.

### Reglas de privacidad
1. El interruptor **Mejorar en línea** en **Ajustes** está **apagado por defecto**.
2. Al activarlo se muestra el aviso dentro de la app:
   `"Si lo activas, la app usará internet solo cuando pulses Mejorar en línea sobre una página."`
3. Mientras haya una petición en curso, se muestra el indicador ámbar **"Conexión activa"** y botón **"Cancelar"**.
4. **Sin servidor por defecto ni telemetría:** no se envía nada salvo que el usuario introduzca una URL `https://...` propia y confirme el envío de esa página.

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
