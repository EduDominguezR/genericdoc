# GenericDoc

Escáner de documentos Android gratuito, de código abierto (GPL-3.0) y **Offline por defecto**.  
Free, open-source (GPL-3.0), **offline-by-default** Android document scanner.

## Español

### Filosofía del proyecto
- **Una sola app, modo Offline por defecto:** Todo el procesado (detección de bordes, perspectiva, filtros, firma, marca de agua, OCR, herramientas PDF y generación de documentos buscables) se ejecuta localmente en el teléfono.
- **Puerta central de red (`NetworkGate`):** GenericDoc funciona sin conexión por defecto y no realiza conexiones en modo Offline. Declara el permiso de Internet solo para ofrecer, si tú lo activas, la comprobación de actualizaciones y la mejora en línea con tu propio servidor.
- **Actualizador directo verificado (distribución GitHub):** Declara `REQUEST_INSTALL_PACKAGES` para instalar directamente los APK de GitHub Releases tras verificar SHA-256, nombre de paquete, certificado de firma y `versionCode` superior. *Nota: antes de publicar en tiendas de aplicaciones de terceros, revisa sus políticas vigentes sobre auto-actualizadores y `REQUEST_INSTALL_PACKAGES`.*
- **Solo español e inglés incluidos de serie:** Incluye `eng.traineddata` y `spa.traineddata` de `tessdata_fast` en `assets/tessdata/` para reconocer texto sin descargar nada.
- **Tutorial guiado y accesible:** En el primer arranque muestra un tutorial paso a paso pensado para personas mayores o sin experiencia, seguido de la elección inicial entre **Sin conexión (recomendado)** y **Con conexión**.
- **Herramientas PDF integradas:** 12 utilidades gratuitas y sin conexión (`PDF a imágenes`, `PDF a imagen larga`, `Unir`, `Extraer`, `Reordenar`, `Comprimir`, `Proteger con contraseña`, `Firmar PDF`, `Marca de agua` y conversión básica a `.docx`, `.pptx` y `.xlsx`) accesibles desde *Documentos -> Herramientas* o mediante *Abrir con* en Android.
- **Sello opcional de GenericDoc:** En la última página del PDF escaneado se coloca un pequeño sello semitransparente (máx. 6 x 6 cm) con código QR local únicamente si hay esquina libre; puede desactivarse en *Ajustes -> Avanzado*.
- Ver detalles del modo Online opcional en `docs/ONLINE_MODE.md` y de publicación en `docs/RELEASING.md`.

### Cómo compilar y verificar el release en local
1. Instala JDK 17+ y Android SDK.
2. Genera una clave de firma local con alias `upload` (si aún no tienes una):
   ```bash
   keytool -genkeypair -v \
     -keystore my-upload-key.jks \
     -alias upload \
     -keyalg RSA -keysize 4096 -validity 10000
   ```
3. Exporta las variables de entorno de firma y ejecuta la compilación y verificación:
   ```bash
   export KEYSTORE_PATH="$PWD/my-upload-key.jks"
   export STORE_PASSWORD="tu_store_password"
   export KEY_PASSWORD="tu_key_password"
   ./scripts/reproducible-build.sh
   ```
   O manualmente:
   ```bash
   ./gradlew :app:testDebugUnitTest :app:processReleaseManifest :app:assembleRelease
   ```

### Peso aproximado del APK por arquitectura (ABI splits)
La compilación `release` incluye bibliotecas nativas de OpenCV y Tesseract únicamente para dispositivos móviles (`armeabi-v7a`, `arm64-v8a`; `x86`/`x86_64` se excluyen del split `release`):
- `armeabi-v7a`: ~34 MB
- `arm64-v8a`: ~45 MB
- `universal` (`armeabi-v7a` + `arm64-v8a`): ~68 MB

## English

### Philosophy
- **Single app, Offline by default:** Edge detection, perspective warp, filters, signature, watermark, OCR, searchable PDF generation, and all 12 PDF tools run locally on-device.
- **Central network gate (`NetworkGate`):** GenericDoc works offline by default and makes no connections in Offline mode. It declares the Internet permission solely to offer, if you enable it, update checks and online enhancement with your own server.
- **Verified direct updater (GitHub distribution):** Declares `REQUEST_INSTALL_PACKAGES` to install verified APKs from GitHub Releases after checking SHA-256, package name, signing certificate, and strictly higher `versionCode`. *Note: before publishing on third-party app stores, review their current policies on self-updaters and `REQUEST_INSTALL_PACKAGES`.*
- **Spanish and English included out of the box:** Bundles `eng.traineddata` and `spa.traineddata` inside the APK so OCR works offline immediately with no downloads.
- See `docs/ONLINE_MODE.md` and `docs/RELEASING.md` for details.

### Licenses
Licensed under **GNU General Public License v3.0 (GPL-3.0-or-later)**. See `LICENSE` and `THIRD_PARTY_NOTICES.md`.
