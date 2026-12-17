#!/usr/bin/env bash
# Compilación reproducible y verificación offline/release de GenericDoc.
#
# Variables de entorno requeridas para firmar el APK release en local:
#   KEYSTORE_PATH   Ruta al almacén .jks/.keystore (por defecto: ./my-upload-key.jks)
#   STORE_PASSWORD  Contraseña del almacén de claves
#   KEY_PASSWORD    Contraseña de la clave con alias "upload"
#
# Cómo crear la clave en local (alias obligatorio: "upload"):
#   keytool -genkeypair -v \
#     -keystore my-upload-key.jks \
#     -alias upload \
#     -keyalg RSA -keysize 4096 -validity 10000
#
# Ejemplo de ejecución en local:
#   export KEYSTORE_PATH="$PWD/my-upload-key.jks"
#   export STORE_PASSWORD="tu_store_password"
#   export KEY_PASSWORD="tu_key_password"
#   ./scripts/reproducible-build.sh
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

export KEYSTORE_PATH="${KEYSTORE_PATH:-$ROOT_DIR/my-upload-key.jks}"
if [[ ! -f "$KEYSTORE_PATH" ]] || [[ -z "${STORE_PASSWORD:-}" ]] || [[ -z "${KEY_PASSWORD:-}" ]]; then
  echo "AVISO: Para firmar :app:assembleRelease define KEYSTORE_PATH, STORE_PASSWORD y KEY_PASSWORD." >&2
  echo "       Genera la clave con: keytool -genkeypair -v -keystore my-upload-key.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000" >&2
fi

echo "==> 1. Verificando ausencia de permiso INTERNET en manifest base (F-Droid offline)..."
if grep -q "android.permission.INTERNET" app/src/main/AndroidManifest.xml; then
  echo "ERROR: app/src/main/AndroidManifest.xml contiene android.permission.INTERNET" >&2
  exit 1
fi

echo "==> 2. Ejecutando tests unitarios y compilación offline (release - F-Droid)..."
./gradlew --no-daemon :app:testDebugUnitTest :app:processReleaseManifest :app:assembleRelease

RELEASE_MANIFEST="app/build/intermediates/merged_manifests/release/processReleaseManifest/AndroidManifest.xml"
if [[ -f "$RELEASE_MANIFEST" ]] && grep -q "android.permission.INTERNET" "$RELEASE_MANIFEST"; then
  echo "ERROR: El manifiesto fusionado de release contiene android.permission.INTERNET ($RELEASE_MANIFEST)" >&2
  exit 1
fi

echo "==> 3. Verificando releaseRuntimeClasspath libre de Google Play Services..."
if ./gradlew --no-daemon :app:dependencies --configuration releaseRuntimeClasspath | grep -E "com\.google\.android\.gms|com\.google\.firebase"; then
  echo "ERROR: Se detectaron dependencias propietarias o de Google Play Services" >&2
  exit 1
fi

echo "==> 4. Ejecutando tests online y compilación opcional (.online)..."
./gradlew --no-daemon :app:testOnlineUnitTest :app:assembleOnline

echo "==> Build reproducible completado:"
echo "    - Offline (F-Droid): app/build/outputs/apk/release/"
echo "    - Online opcional:   app/build/outputs/apk/online/"
