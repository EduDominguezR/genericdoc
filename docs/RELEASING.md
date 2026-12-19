# Publicación de versiones y APK (GitHub Releases)

Este documento describe cómo configurar el repositorio y publicar nuevas versiones firmadas de **GenericDoc** mediante GitHub Actions (`.github/workflows/release.yml`).

## 1. Secretos obligatorios en GitHub

Configúralos en **GitHub → Settings → Secrets and variables → Actions → New repository secret**:

| Secreto | Contenido | Notas |
| :--- | :--- | :--- |
| `KEYSTORE_BASE64` | Archivo `.jks` codificado en Base64 en una sola línea | Ejemplo: `base64 -w 0 my-upload-key.jks` (Linux) o `base64 -i my-upload-key.jks \| tr -d '\n'` (macOS). |
| `STORE_PASSWORD` | Contraseña del keystore | Usada por `signingConfigs.release.storePassword`. |
| `KEY_PASSWORD` | Contraseña de la clave privada | Usada por `signingConfigs.release.keyPassword`. |

### Requisitos de la clave de firma
- El **alias** de la clave dentro del keystore **debe ser exactamente `upload`** (`keyAlias = "upload"` en `app/build.gradle.kts`).
- **Usa SIEMPRE la misma clave de firma en todas las versiones.** Android y el actualizador interno (`ApkUpdateVerifier`) verifican el certificado antes de instalar: si cambias el keystore o el alias, las actualizaciones serán rechazadas sobre instalaciones previas. Guarda una copia de seguridad segura del `.jks` y sus contraseñas fuera de Git.

## 2. Pasos para lanzar una nueva versión (en orden exacto)

1. Actualiza **`versionCode`** (entero creciente, p. ej. `2`) y **`versionName`** (p. ej. `"1.1"`) en `app/build.gradle.kts`, y añade la entrada correspondiente (`## 1.1`) en `CHANGELOG.md`.
2. Ejecuta las comprobaciones locales previas desde la raíz del repositorio:
   ```bash
   ./scripts/check-release.sh v1.1
   ```
   En Windows, ejecútalo desde **Git Bash** con `bash scripts/check-release.sh v1.0` (sustituyendo por el tag correspondiente). El flujo `.github/workflows/release.yml` también ejecuta este mismo script automáticamente al subir un tag.
   Verifica `versionName`/`versionCode`, coincidencia del tag propuesto, `versionCode` estrictamente mayor que el tag anterior, existencia del esquema JSON de Room en `app/schemas/`, paridad ES/EN en `strings.xml` (usando `python3` o `python`) y ausencia de frases prohibidas u obsoletas en `README.md`.
3. Sube los cambios a GitHub (`git add`, `git commit`, `git push`). El flujo `.github/workflows/ci.yml` ejecuta las pruebas unitarias en cada push a `main` y pull request.
4. Lanza primero la **ejecución de prueba manual (`workflow_dispatch`)** del flujo **Publicar APK** en **GitHub → Actions → Publicar APK → Run workflow**.
   - Ejecuta pruebas, compila `:app:assembleRelease` firmado, calcula `SHA256SUMS`, imprime el resumen de tamaños y contenido de `lib/` (para confirmar que no hay `x86`/`x86_64`) y sube el artefacto `genericdoc-release-dryrun` (retención de 7 días) **sin crear ninguna Release**.
5. Descarga el artefacto `genericdoc-release-dryrun` e **instálalo y pruébalo en un teléfono real**.
6. Solo cuando todo funcione en el teléfono, crea y sube el tag con el prefijo **`v`** seguido del mismo `versionName`:
   ```bash
   git tag v1.1
   git push origin v1.1
   ```
7. Al subir el tag, `.github/workflows/release.yml`:
   - Verifica que `${GITHUB_REF_NAME#v}` coincida con `versionName` en `app/build.gradle.kts`.
   - Descarga los tags (`git fetch --tags --force`), obtiene el tag `v*` anterior más reciente por orden de versión y comprueba que el `versionCode` actual sea **estrictamente mayor** que el de `<tag_anterior>:app/build.gradle.kts` (si no existe un tag anterior, por ser la primera release, omite la comprobación). Si no es mayor, el flujo falla antes de compilar.
   - Ejecuta `./gradlew :app:testDebugUnitTest --no-daemon` (aborta si algún test falla).
   - Compila `:app:assembleRelease`, genera `SHA256SUMS` e imprime el resumen de APK y `lib/`.
   - Publica los APK y `SHA256SUMS` en GitHub Releases. El cuerpo de la Release de GitHub es exactamente el texto que el usuario ve dentro del diálogo de actualización de la app (`UpdateAvailableDialog`); por ello conviene redactar la entrada `## <versión>` en `CHANGELOG.md` antes de publicar. Si esa sección existe, el flujo la usa automáticamente con `gh release create --notes-file`; si no existe, recurre a `--generate-notes`.

## 3. Convención de nombres de los artefactos publicados

Cada GitHub Release genera y adjunta los siguientes archivos en `dist/`:

- **APK unificado por arquitectura:** `GenericDoc-<versión>-<abi>.apk`
  - Ejemplo: `GenericDoc-1.1-arm64-v8a.apk`, `GenericDoc-1.1-armeabi-v7a.apk`, `GenericDoc-1.1-universal.apk`
- **Sumas de verificación:** `SHA256SUMS` (generado con `sha256sum *.apk` en formato `<hash>  <nombre>`).

## 4. Nota sobre tiendas de aplicaciones

Las releases de este repositorio incluyen el auto-actualizador directo y el permiso `REQUEST_INSTALL_PACKAGES`. Antes de publicar GenericDoc en tiendas de aplicaciones de terceros, revisa sus políticas vigentes sobre auto-actualizadores y `REQUEST_INSTALL_PACKAGES`.
