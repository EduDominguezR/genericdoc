# GenericDoc

Escáner de documentos Android gratuito, de código abierto (GPL-3.0) y diseñado para funcionar sin conexión.  
Free, open-source (GPL-3.0), offline-first Android document scanner.

## Español

### Filosofía del proyecto
- **Procesado 100 % en tu teléfono:** Detección de bordes, corrección de perspectiva, filtros de mejora de documentos (`Original`, `Color mágico`, `Gris limpio`, `Documento B/N` con intensidad ajustable y aplicación a todas las páginas), firma, marca de agua, OCR, herramientas PDF y generación de documentos buscables se ejecutan localmente con OpenCV, Tesseract y PdfBox-Android.
- **Privacidad y actualizaciones (`NetworkGate`):** GenericDoc funciona sin conexión. Solo usa Internet, cuando tú lo pides, para buscar e instalar actualizaciones. Si estás con datos móviles, te lo avisamos antes.
- **Actualizador manual verificado (distribución GitHub):** Solo comprueba actualizaciones cuando pulsas *Buscar actualizaciones* en *Ajustes → Acerca de y actualizaciones*. Declara `ACCESS_NETWORK_STATE` para detectar Wi-Fi frente a datos móviles y `REQUEST_INSTALL_PACKAGES` para instalar APK de GitHub Releases tras verificar SHA-256, nombre de paquete, certificado de firma y `versionCode` superior. *Nota: antes de publicar en tiendas de aplicaciones de terceros, revisa sus políticas vigentes sobre auto-actualizadores y `REQUEST_INSTALL_PACKAGES`.*
- **Solo español e inglés incluidos de serie:** Incluye `eng.traineddata` y `spa.traineddata` de `tessdata_fast` en `assets/tessdata/` para reconocer texto sin descargar nada.
- **Tutorial guiado y accesible:** En el primer arranque muestra un tutorial paso a paso pensado para personas mayores o sin experiencia.
- **Herramientas PDF integradas:** 12 utilidades gratuitas y sin conexión (`PDF a imágenes`, `PDF a imagen larga`, `Unir`, `Extraer`, `Reordenar`, `Comprimir`, `Proteger con contraseña`, `Firmar PDF`, `Marca de agua` y conversión básica a `.docx`, `.pptx` y `.xlsx`) accesibles desde *Documentos -> Herramientas* o mediante *Abrir con* en Android.
- **Sello opcional de GenericDoc:** En la última página del PDF escaneado se coloca un pequeño sello semitransparente (máx. 6 x 6 cm) con código QR local únicamente si hay esquina libre; puede desactivarse en *Ajustes -> Avanzado*.
- Ver detalles de publicación en `docs/RELEASING.md`.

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
- **100% on-device processing:** Edge detection, perspective warp, document enhancement filters (`Original`, `Magic Color`, `Clean Gray`, `B&W Doc` with adjustable intensity and apply-to-all), signature, watermark, OCR, searchable PDF generation, and all 12 PDF tools run locally with OpenCV, Tesseract, and PdfBox-Android.
- **Privacy & updates (`NetworkGate`):** GenericDoc works offline. It only uses the Internet, when you ask, to check for and install updates. If you are on mobile data, we let you know first.
- **Verified manual updater (GitHub distribution):** Checks for updates only when you tap *Check for updates* in *Settings → About & Updates*. Declares `ACCESS_NETWORK_STATE` to distinguish Wi-Fi from mobile data and `REQUEST_INSTALL_PACKAGES` to install verified APKs from GitHub Releases after checking SHA-256, package name, signing certificate, and strictly higher `versionCode`. *Note: before publishing on third-party app stores, review their current policies on self-updaters and `REQUEST_INSTALL_PACKAGES`.*
- **Spanish and English included out of the box:** Bundles `eng.traineddata` and `spa.traineddata` inside the APK so OCR works offline immediately with no downloads.
- See `docs/RELEASING.md` for release details.

### Licenses
Licensed under **GNU General Public License v3.0 (GPL-3.0-or-later)**. See `LICENSE` and `THIRD_PARTY_NOTICES.md`.
