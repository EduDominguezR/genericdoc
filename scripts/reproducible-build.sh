#!/usr/bin/env bash
# Compilación reproducible y verificación release de GenericDoc (app unificada).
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

echo "==> 1. Ejecutando pruebas unitarias y procesando manifest release..."
./gradlew --no-daemon :app:testDebugUnitTest :app:processReleaseManifest

RELEASE_MANIFEST="app/build/intermediates/merged_manifests/release/processReleaseManifest/AndroidManifest.xml"
if [[ -f "$RELEASE_MANIFEST" ]]; then
  grep -q "android.permission.INTERNET" "$RELEASE_MANIFEST"
  grep -q "android.permission.REQUEST_INSTALL_PACKAGES" "$RELEASE_MANIFEST"
  grep -q 'android:usesCleartextTraffic="false"' "$RELEASE_MANIFEST"
  grep -q 'network_security_config' "$RELEASE_MANIFEST"
  echo "    Manifest release verificado (INTERNET, REQUEST_INSTALL_PACKAGES, HTTPS obligatorio)."
fi

echo "==> 2. Verificando releaseRuntimeClasspath libre de Google Play Services..."
if ./gradlew --no-daemon :app:dependencies --configuration releaseRuntimeClasspath | grep -E "com\.google\.android\.gms|com\.google\.firebase"; then
  echo "ERROR: Se detectaron dependencias propietarias o de Google Play Services" >&2
  exit 1
fi

echo "==> 3. Compilando APK release unificado..."
./gradlew --no-daemon :app:assembleRelease

echo "==> Build reproducible completado:"
echo "    - APK release: app/build/outputs/apk/release/"
