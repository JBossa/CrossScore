#!/usr/bin/env bash
# Instala la cadena de herramientas que necesitan core/, apps/android y apps/windows.
# Las versiones están fijadas: uniffi-bindgen-cs debe coincidir con la versión de uniffi del workspace.
set -euo pipefail

cd "$(dirname "$0")/../core"

echo "==> Toolchain de Rust (core/rust-toolchain.toml)"
rustup show active-toolchain || rustup toolchain install
rustup show

echo "==> cargo-ndk (compilar el core para Android)"
cargo install cargo-ndk --version 4.1.2 --locked

echo "==> uniffi-bindgen-cs (bindings de C# para Windows)"
cargo install uniffi-bindgen-cs \
  --git https://github.com/NordSecurity/uniffi-bindgen-cs \
  --tag v0.12.0+v0.32.0 --locked

echo "==> vpk (empaquetado de Windows con Velopack)"
VPK_VERSION="1.2.161"
if dotnet tool list -g | grep -qiE "^vpk[[:space:]]+${VPK_VERSION}([[:space:]]|\$)"; then
  echo "vpk ${VPK_VERSION} ya está instalado."
else
  dotnet tool install -g vpk --version "${VPK_VERSION}" \
    || dotnet tool update -g vpk --version "${VPK_VERSION}" --allow-downgrade
fi

echo "Listo."
