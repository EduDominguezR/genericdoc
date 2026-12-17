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
- **Usa SIEMPRE la misma clave de firma en todas las versiones.** Android verifica el certificado al actualizar una app instalada: si cambias el keystore o el alias, Android rechazará cualquier actualización sobre instalaciones previas. Guarda una copia de seguridad segura del `.jks` y sus contraseñas fuera de Git.

## 2. Pasos para lanzar una nueva versión

1. Actualiza **`versionCode`** (entero creciente, p. ej. `2`) y **`versionName`** (p. ej. `"1.1"`) en `app/build.gradle.kts`.
2. Sube los cambios a GitHub (`git add`, `git commit`, `git push`).
3. Crea y sube un tag con el prefijo **`v`** seguido del mismo `versionName` (p. ej. `v1.1`):
   ```bash
   git tag v1.1
   git push origin v1.1
   ```
4. El flujo comprueba automáticamente que `${GITHUB_REF_NAME#v}` coincida con `versionName` en `app/build.gradle.kts`. **Si no coinciden, la compilación falla a propósito** para evitar publicar APK mal etiquetados.

## 3. Convención de nombres de los artefactos publicados

Cada GitHub Release genera y adjunta los siguientes archivos en `dist/`:

- **Variante offline (F-Droid / estándar):** `GenericDoc-<versión>-<abi>.apk`
  - Ejemplo: `GenericDoc-1.1-arm64-v8a.apk`, `GenericDoc-1.1-armeabi-v7a.apk`, `GenericDoc-1.1-universal.apk`
- **Variante online:** `GenericDoc-online-<versión>-<abi>.apk`
  - Ejemplo: `GenericDoc-online-1.1-arm64-v8a.apk`, `GenericDoc-online-1.1-armeabi-v7a.apk`, `GenericDoc-online-1.1-universal.apk`
- **Sumas de verificación:** `SHA256SUMS` (generado con `sha256sum *.apk` en formato `<hash>  <nombre>`).
