#!/usr/bin/env bash
set -euo pipefail

# Uso: ./scripts/check-release.sh <tag-propuesto>
# Ejemplo: ./scripts/check-release.sh v1.0

if [ ! -f "app/build.gradle.kts" ]; then
  echo "ERROR: Ejecuta este script desde la raíz del repositorio (falta app/build.gradle.kts)." >&2
  exit 1
fi

PROPOSED_TAG="${1:-}"
if [ -z "$PROPOSED_TAG" ]; then
  echo "ERROR: Indica el tag propuesto como argumento." >&2
  echo "Uso: ./scripts/check-release.sh v1.0" >&2
  exit 1
fi

FAILURES=0
fail() {
  echo "FALLO: $1" >&2
  FAILURES=$((FAILURES + 1))
}
ok() {
  echo "OK: $1"
}

# 1. Leer versionName y versionCode
VERSION_NAME=$(grep -oP 'versionName\s*=\s*"\K[^"]+' app/build.gradle.kts | head -1 || true)
VERSION_CODE=$(grep -oP 'versionCode\s*=\s*\K[0-9]+' app/build.gradle.kts | head -1 || true)

if [ -z "$VERSION_NAME" ]; then
  fail "No se pudo leer versionName en app/build.gradle.kts."
else
  ok "versionName=$VERSION_NAME"
fi

if [ -z "$VERSION_CODE" ]; then
  fail "No se pudo leer versionCode en app/build.gradle.kts."
else
  ok "versionCode=$VERSION_CODE"
fi

# 2. Verificar tag propuesto == v<versionName>
if [[ "$PROPOSED_TAG" != v* ]]; then
  fail "El tag propuesto ($PROPOSED_TAG) debe empezar por 'v' (ej. v${VERSION_NAME:-1.0})."
elif [ -n "$VERSION_NAME" ]; then
  TAG_VER="${PROPOSED_TAG#v}"
  if [ "$TAG_VER" != "$VERSION_NAME" ]; then
    fail "El tag ($PROPOSED_TAG -> $TAG_VER) no coincide con versionName ($VERSION_NAME) en app/build.gradle.kts."
  else
    ok "El tag propuesto ($PROPOSED_TAG) coincide con versionName ($VERSION_NAME)."
  fi
fi

# 3. Verificar versionCode > tag anterior (si existe un repositorio Git con tags previos)
if [ -n "$VERSION_CODE" ]; then
  if git rev-parse --git-dir >/dev/null 2>&1; then
    PREV_TAG=$(git tag --list 'v*' --sort=-v:refname | grep -Fxv "$PROPOSED_TAG" | head -n 1 || true)
    if [ -z "$PREV_TAG" ]; then
      ok "No hay tags previos v*; se omite la comparación de versionCode (primera release)."
    else
      PREV_CODE=$(git show "${PREV_TAG}:app/build.gradle.kts" 2>/dev/null | grep -oP 'versionCode\s*=\s*\K[0-9]+' | head -1 || true)
      if [ -z "$PREV_CODE" ]; then
        fail "No se pudo leer versionCode en ${PREV_TAG}:app/build.gradle.kts."
      elif [ "$VERSION_CODE" -le "$PREV_CODE" ]; then
        fail "versionCode actual ($VERSION_CODE) debe ser estrictamente mayor que el de $PREV_TAG ($PREV_CODE)."
      else
        ok "versionCode ($VERSION_CODE) > $PREV_TAG ($PREV_CODE)."
      fi
    fi
  else
    echo "AVISO: No se detectó repositorio Git; se omite la comparación de tags previos."
  fi
fi

# 4. Verificar esquema Room JSON para la versión actual
APP_DB_FILE="app/src/main/java/com/genericdoc/app/data/local/AppDatabase.kt"
if [ ! -f "$APP_DB_FILE" ]; then
  fail "No se encontró $APP_DB_FILE."
else
  ROOM_VERSION=$(grep -oP 'version\s*=\s*\K[0-9]+' "$APP_DB_FILE" | head -1 || true)
  SCHEMA_JSON="app/schemas/com.genericdoc.app.data.local.AppDatabase/${ROOM_VERSION}.json"
  if [ -z "$ROOM_VERSION" ]; then
    fail "No se pudo leer la versión de Room en $APP_DB_FILE."
  elif [ ! -f "$SCHEMA_JSON" ]; then
    fail "Falta el esquema exportado de Room: $SCHEMA_JSON."
  else
    ok "Esquema Room presente: $SCHEMA_JSON"
  fi
fi

# 5. Verificar paridad y ausencia de duplicados en strings.xml (ES / EN)
PYTHON_BIN=""
if command -v python3 >/dev/null 2>&1; then
  PYTHON_BIN="python3"
elif command -v python >/dev/null 2>&1; then
  PYTHON_BIN="python"
fi

if [ -z "$PYTHON_BIN" ]; then
  echo "AVISO: No se encontró python3 ni python; se omite únicamente la comprobación de paridad ES/EN de strings.xml."
elif "$PYTHON_BIN" - <<'PY'
import sys, xml.etree.ElementTree as ET

def load(path):
    tree = ET.parse(path)
    return [el.attrib["name"] for el in tree.getroot().findall("string")]

es = load("app/src/main/res/values/strings.xml")
en = load("app/src/main/res/values-en/strings.xml")
es_set, en_set = set(es), set(en)
only_es = sorted(es_set - en_set)
only_en = sorted(en_set - es_set)
dupes_es = sorted({k for k in es if es.count(k) > 1})
dupes_en = sorted({k for k in en if en.count(k) > 1})

errs = []
if only_es: errs.append(f"Solo en ES: {only_es}")
if only_en: errs.append(f"Solo en EN: {only_en}")
if dupes_es: errs.append(f"Duplicadas en ES: {dupes_es}")
if dupes_en: errs.append(f"Duplicadas en EN: {dupes_en}")
if errs:
    for e in errs:
        print(f"FALLO: strings.xml -> {e}", file=sys.stderr)
    sys.exit(1)
print(f"OK: strings.xml ES/EN idénticos ({len(es)} claves, sin duplicados).")
PY
then
  :
else
  FAILURES=$((FAILURES + 1))
fi

# 6. Verificar que README.md no contenga frases prohibidas
if [ ! -f "README.md" ]; then
  fail "No se encontró README.md."
else
  if grep -inE 'sin permiso internet|no puede conectarse|modo online|modo offline|online_mode' README.md; then
    fail "README.md contiene frases prohibidas u obsoletas ('sin permiso INTERNET', 'no puede conectarse', 'modo online/offline' o 'ONLINE_MODE')."
  else
    ok "README.md sin frases prohibidas."
  fi
fi

if [ "$FAILURES" -gt 0 ]; then
  echo ""
  echo "Comprobación previa fallida ($FAILURES error(es))." >&2
  exit 1
fi

echo ""
echo "Todas las comprobaciones previas para $PROPOSED_TAG pasaron correctamente."
