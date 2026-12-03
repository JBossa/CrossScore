#!/usr/bin/env bash
# Gestiona la versión única del repositorio (core/Cargo.toml, apps/windows/Directory.Build.props
# y apps/android/androidApp/build.gradle.kts) y mantiene sincronizado core/Cargo.lock.
#
# Uso:
#   scripts/version.sh <x.y.z>        Actualiza los tres sitios y Cargo.lock.
#   scripts/version.sh --check vX.Y.Z Comprueba que los tres sitios coinciden con la etiqueta.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CARGO_TOML="${ROOT_DIR}/core/Cargo.toml"
CARGO_LOCK="${ROOT_DIR}/core/Cargo.lock"
WINDOWS_PROPS="${ROOT_DIR}/apps/windows/Directory.Build.props"
ANDROID_GRADLE="${ROOT_DIR}/apps/android/androidApp/build.gradle.kts"

usage() {
  echo "Uso: $0 <x.y.z> | --check vX.Y.Z" >&2
  exit 2
}

validate_semver() {
  local ver="$1"
  if [[ ! "$ver" =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]]; then
    echo "Error: versión inválida '$ver' (se esperaba semver x.y.z sin prefijo)." >&2
    exit 1
  fi
  local major="${BASH_REMATCH[1]}"
  local minor="${BASH_REMATCH[2]}"
  local patch="${BASH_REMATCH[3]}"
  if (( minor >= 100 || patch >= 100 )); then
    echo "Error: minor y patch deben ser < 100 para versionCode = major*10000 + minor*100 + patch." >&2
    exit 1
  fi
  local code=$(( major * 10000 + minor * 100 + patch ))
  if (( code < 1 )); then
    echo "Error: versionCode calculado ($code) debe ser >= 1." >&2
    exit 1
  fi
}

compute_version_code() {
  local ver="$1"
  local IFS='.'
  read -r major minor patch <<< "$ver"
  echo $(( 10#$major * 10000 + 10#$minor * 100 + 10#$patch ))
}

read_cargo_version() {
  awk '
    { sub(/\r$/, "") }
    /^\[.*\]$/ { in_section = ($0 == "[workspace.package]"); next }
    in_section && /^version[[:space:]]*=[[:space:]]*"[^"]+"/ {
      line = $0
      sub(/^version[[:space:]]*=[[:space:]]*"/, "", line)
      sub(/".*$/, "", line)
      print line
      exit
    }
  ' "$CARGO_TOML"
}

read_windows_version() {
  awk '
    { sub(/\r$/, "") }
    /<Version>[^<]+<\/Version>/ {
      line = $0
      sub(/^.*<Version>/, "", line)
      sub(/<\/Version>.*$/, "", line)
      print line
      exit
    }
  ' "$WINDOWS_PROPS"
}

read_android_version_name() {
  awk '
    { sub(/\r$/, "") }
    /^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"[^"]+"/ {
      line = $0
      sub(/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"/, "", line)
      sub(/".*$/, "", line)
      print line
      exit
    }
  ' "$ANDROID_GRADLE"
}

read_android_version_code() {
  awk '
    { sub(/\r$/, "") }
    /^[[:space:]]*versionCode[[:space:]]*=[[:space:]]*[0-9]+/ {
      line = $0
      sub(/^[[:space:]]*versionCode[[:space:]]*=[[:space:]]*/, "", line)
      sub(/[^0-9].*$/, "", line)
      print line
      exit
    }
  ' "$ANDROID_GRADLE"
}

read_cargo_lock_ffi_version() {
  awk '
    { sub(/\r$/, "") }
    /^name = "logros-ffi"$/ { found = 1; next }
    found && /^version = "[^"]+"/ {
      line = $0
      sub(/^version = "/, "", line)
      sub(/".*$/, "", line)
      print line
      exit
    }
    found && /^\[\[package\]\]/ { found = 0 }
  ' "$CARGO_LOCK"
}

check_version() {
  local tag="$1"
  if [[ ! "$tag" =~ ^v(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]]; then
    echo "Error: etiqueta inválida '$tag' (se esperaba vX.Y.Z)." >&2
    exit 1
  fi
  local expected="${tag#v}"
  validate_semver "$expected"
  local expected_code
  expected_code="$(compute_version_code "$expected")"

  local cargo_ver windows_ver android_name android_code lock_ver
  cargo_ver="$(read_cargo_version)"
  windows_ver="$(read_windows_version)"
  android_name="$(read_android_version_name)"
  android_code="$(read_android_version_code)"
  lock_ver="$(read_cargo_lock_ffi_version)"

  local failed=0
  if [[ "$cargo_ver" != "$expected" ]]; then
    echo "Error: core/Cargo.toml tiene version='$cargo_ver', se esperaba '$expected'." >&2
    failed=1
  fi
  if [[ "$windows_ver" != "$expected" ]]; then
    echo "Error: apps/windows/Directory.Build.props tiene <Version>$windows_ver</Version>, se esperaba '$expected'." >&2
    failed=1
  fi
  if [[ "$android_name" != "$expected" ]]; then
    echo "Error: apps/android/androidApp/build.gradle.kts tiene versionName='$android_name', se esperaba '$expected'." >&2
    failed=1
  fi
  if [[ "$android_code" != "$expected_code" ]]; then
    echo "Error: apps/android/androidApp/build.gradle.kts tiene versionCode='$android_code', se esperaba '$expected_code'." >&2
    failed=1
  fi
  if [[ "$lock_ver" != "$expected" ]]; then
    echo "Error: core/Cargo.lock (logros-ffi) tiene version='$lock_ver', se esperaba '$expected'." >&2
    failed=1
  fi

  if (( failed != 0 )); then
    exit 1
  fi

  echo "OK: versión ${expected} (versionCode=${expected_code}) coincide con ${tag}."
}

rewrite_cargo_toml() {
  local ver="$1"
  local tmp="${CARGO_TOML}.tmp.$$"
  awk -v ver="$ver" '
    BEGIN { in_section = 0; replaced = 0 }
    {
      cr = (sub(/\r$/, "") ? "\r" : "")
      if ($0 ~ /^\[.*\]$/) {
        in_section = ($0 == "[workspace.package]")
      } else if (in_section && !replaced && $0 ~ /^version[[:space:]]*=[[:space:]]*"[^"]+"/) {
        sub(/"[^"]+"/, "\"" ver "\"")
        replaced = 1
      }
      print $0 cr
    }
    END { if (!replaced) exit 1 }
  ' "$CARGO_TOML" > "$tmp" || { rm -f "$tmp"; echo "Error: no se pudo actualizar version en core/Cargo.toml." >&2; exit 1; }
  mv "$tmp" "$CARGO_TOML"
}

rewrite_windows_props() {
  local ver="$1"
  local tmp="${WINDOWS_PROPS}.tmp.$$"
  awk -v ver="$ver" '
    BEGIN { replaced = 0 }
    {
      cr = (sub(/\r$/, "") ? "\r" : "")
      if (!replaced && $0 ~ /<Version>[^<]+<\/Version>/) {
        sub(/<Version>[^<]+<\/Version>/, "<Version>" ver "</Version>")
        replaced = 1
      }
      print $0 cr
    }
    END { if (!replaced) exit 1 }
  ' "$WINDOWS_PROPS" > "$tmp" || { rm -f "$tmp"; echo "Error: no se pudo actualizar <Version> en apps/windows/Directory.Build.props." >&2; exit 1; }
  mv "$tmp" "$WINDOWS_PROPS"
}

rewrite_android_gradle() {
  local ver="$1"
  local code="$2"
  local tmp="${ANDROID_GRADLE}.tmp.$$"
  awk -v ver="$ver" -v code="$code" '
    BEGIN { rep_name = 0; rep_code = 0 }
    {
      cr = (sub(/\r$/, "") ? "\r" : "")
      if (!rep_code && $0 ~ /^[[:space:]]*versionCode[[:space:]]*=[[:space:]]*[0-9]+/) {
        sub(/=[[:space:]]*[0-9]+/, "= " code)
        rep_code = 1
      } else if (!rep_name && $0 ~ /^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"[^"]+"/) {
        sub(/=[[:space:]]*"[^"]+"/, "= \"" ver "\"")
        rep_name = 1
      }
      print $0 cr
    }
    END { if (!rep_code || !rep_name) exit 1 }
  ' "$ANDROID_GRADLE" > "$tmp" || { rm -f "$tmp"; echo "Error: no se pudo actualizar versionName/versionCode en apps/android/androidApp/build.gradle.kts." >&2; exit 1; }
  mv "$tmp" "$ANDROID_GRADLE"
}

set_version() {
  local ver="$1"
  validate_semver "$ver"
  local code
  code="$(compute_version_code "$ver")"

  rewrite_cargo_toml "$ver"
  rewrite_windows_props "$ver"
  rewrite_android_gradle "$ver" "$code"

  cargo update -w --offline --manifest-path "$CARGO_TOML"

  check_version "v${ver}"
}

if (( $# == 2 )) && [[ "$1" == "--check" ]]; then
  check_version "$2"
elif (( $# == 1 )) && [[ "$1" != --* ]]; then
  set_version "$1"
else
  usage
fi
