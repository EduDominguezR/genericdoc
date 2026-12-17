# GenericDoc

Escáner de documentos Android gratuito, de código abierto (GPL-3.0) y diseñado para funcionar sin conexión.  
Free, open-source (GPL-3.0), offline-first Android document scanner.

## Español

### Filosofía del proyecto
- **Sin nube ni cuentas:** Todo el procesado (detección de bordes, perspectiva, filtros, firma, marca de agua, OCR, herramientas PDF y generación de documentos buscables) se ejecuta localmente en el teléfono.
- **Solo español e inglés incluidos de serie:** Incluye `eng.traineddata` y `spa.traineddata` de `tessdata_fast` en `assets/tessdata/` para reconocer texto sin descargar nada.
- **Tutorial guiado y accesible:** En el primer arranque muestra un tutorial paso a paso pensado para personas mayores o sin experiencia, con texto grande, ilustraciones claras, práctica con un documento de ejemplo, locución opcional solo con voces sin conexión y consejos breves que no vuelven a molestar.
- **Herramientas PDF integradas:** 12 utilidades gratuitas y sin conexión (`PDF a imágenes`, `PDF a imagen larga`, `Unir`, `Extraer`, `Reordenar`, `Comprimir`, `Proteger con contraseña`, `Firmar PDF`, `Marca de agua` y conversión básica a `.docx`, `.pptx` y `.xlsx`) accesibles desde *Documentos -> Herramientas* o mediante *Abrir con* en Android.
- **Sello opcional de GenericDoc:** En la última página del PDF escaneado se coloca un pequeño sello semitransparente (máx. 6 x 6 cm) con código QR local únicamente si hay esquina libre; puede desactivarse en *Ajustes -> Avanzado*.
- **Dos variantes (`release` offline y `online` opcional):**
  - **Compilación `release` (F-Droid):** sin permiso `INTERNET`, sin clases de red ni telemetría. **Solo esta versión se publica en F-Droid.**
  - **Compilación `online` (`com.genericdoc.app.online`):** opcional e independiente; desactivada por defecto hasta activar *Mejorar en línea* en Ajustes. Ver `docs/ONLINE_FLAVOR.md`.

### Cómo compilar y verificar el release en local
1. Instala JDK 17+ y Android SDK.
2. Genera una clave de firma local con alias `upload` (si aún no tienes una):
   ```bash
   keytool -genkeypair -v \
     -keystore my-upload-key.jks \
     -alias upload \
     -keyalg RSA -keysize 4096 -validity 10000
   ```
3. Exporta las variables de entorno de firma y ejecuta la compilación y verificación offline (`release` con R8 + comprobación de ausencia de `INTERNET` y variante `online` opcional):
   ```bash
   export KEYSTORE_PATH="$PWD/my-upload-key.jks"
   export STORE_PASSWORD="tu_store_password"
   export KEY_PASSWORD="tu_key_password"
   ./scripts/reproducible-build.sh
   ```
   O manualmente solo para el APK `release` offline:
   ```bash
   ./gradlew :app:testDebugUnitTest :app:processReleaseManifest :app:assembleRelease
   ! grep -q "android.permission.INTERNET" app/build/intermediates/merged_manifests/release/processReleaseManifest/AndroidManifest.xml
   ```

### Peso aproximado del APK por arquitectura (ABI splits)
La compilación `release` incluye bibliotecas nativas de OpenCV y Tesseract únicamente para dispositivos móviles (`armeabi-v7a`, `arm64-v8a`, mientras que `x86_64` se mantiene solo en `debug` para emulador) además de los modelos `tessdata_fast` (`eng` + `spa`, ~6 MB):
- **APK dividido por ABI (`splits.abi` en `assembleRelease` / `assembleOnline`):**
  - `armeabi-v7a`: ~34 MB (nativas ~22,5 MB + DEX/recursos/`tessdata` ~11–13 MB)
  - `arm64-v8a`: ~45 MB (nativas ~33,5 MB + DEX/recursos/`tessdata` ~11–13 MB)
- **APK universal (`armeabi-v7a` + `arm64-v8a`):** ~68 MB. Los splits reducen entre un 33 % y un 50 % el tamaño de descarga según la arquitectura del dispositivo.

## English

### Philosophy
- **Offline and private:** Edge detection, perspective warp, filters, signature, watermark, OCR, searchable PDF generation, and all 12 PDF tools run strictly on-device.
- **Spanish and English included out of the box:** Bundles `eng.traineddata` and `spa.traineddata` inside the APK so OCR works offline immediately with no downloads.
- **Senior-friendly guided tutorial & PDF tools:** Step-by-step onboarding with practice document, optional offline-only TTS, smart non-overlapping optional PDF stamp, and 12 offline PDF tools including *Open with* support.
- **Strict `release` (F-Droid) vs optional `online` variant:** Only the completely offline `release` build (zero `INTERNET` permission, zero network classes) is distributed on F-Droid. The optional `.online` buildType only provides *Improve online* and is documented in `docs/ONLINE_FLAVOR.md`.

### Licenses
Licensed under **GNU General Public License v3.0 (GPL-3.0-or-later)**. See `LICENSE` and `THIRD_PARTY_NOTICES.md`.
