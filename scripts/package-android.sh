#!/usr/bin/env bash
set -euo pipefail

repo_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
version="$(awk '
    /^[[:space:]]*\[workspace\.package\][[:space:]]*(#.*)?$/ { in_workspace_package = 1; next }
    /^[[:space:]]*\[/ { in_workspace_package = 0 }
    in_workspace_package && /^[[:space:]]*version[[:space:]]*=[[:space:]]*"[^"]+"/ {
        split($0, fields, "\"")
        print fields[2]
        exit
    }
' "$repo_dir/core/Cargo.toml")"
if [[ -z "$version" ]]; then
    printf 'Falta [workspace.package] version en core/Cargo.toml.\n' >&2
    exit 1
fi

cd -- "$repo_dir/apps/android"
bash ./gradlew :androidApp:assembleRelease

destination="$repo_dir/dist/android/CrossScore-$version"
mkdir -p -- "$(dirname -- "$destination")"
cp -- androidApp/build/outputs/apk/release/androidApp-release.apk "$destination.apk"
cp -- androidApp/build/outputs/mapping/release/mapping.txt "$destination-mapping.txt"
printf 'APK generado en %s\nMapa de R8 generado en %s\n' "$destination.apk" "$destination-mapping.txt"
