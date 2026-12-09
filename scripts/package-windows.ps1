<#
.SYNOPSIS
    Empaqueta la app de Windows (WinUI 3) con Velopack y genera el instalador y el portable en dist/windows/releases/.
.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts/package-windows.ps1
.EXAMPLE
    pwsh scripts/package-windows.ps1 -Version 0.7.0 -SignParams "/fd SHA256 ..."
#>
[CmdletBinding()]
param(
    [string]$Version,
    [string]$SignParams
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$cargoToml = Join-Path $repoRoot 'core\Cargo.toml'
$appProject = Join-Path $repoRoot 'apps\windows\src\Logros.App'
$iconPath = Join-Path $repoRoot 'apps\windows\src\Logros.App\Assets\crossscore.ico'
$publishDir = Join-Path $repoRoot 'dist\windows\publish'
$releasesDir = Join-Path $repoRoot 'dist\windows\releases'
$setupExe = Join-Path $releasesDir 'CrossScore-win-Setup.exe'
$portableZip = Join-Path $releasesDir 'CrossScore-win-Portable.zip'

function Get-WorkspaceVersion {
    param([string]$Path)

    if (-not (Test-Path -LiteralPath $Path)) {
        throw "No se encontro $Path."
    }

    $inWorkspacePackage = $false
    foreach ($rawLine in [System.IO.File]::ReadLines($Path)) {
        $line = $rawLine.Trim()
        if ($line.StartsWith('[') -and $line.EndsWith(']')) {
            $inWorkspacePackage = ($line -eq '[workspace.package]')
            continue
        }
        if ($inWorkspacePackage -and $line -match '^version\s*=\s*"([^"]+)"') {
            return $Matches[1]
        }
    }

    throw "No se encontro version en [workspace.package] dentro de $Path."
}

if ([string]::IsNullOrWhiteSpace($Version)) {
    $Version = Get-WorkspaceVersion -Path $cargoToml
}

if ($Version -notmatch '^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$') {
    throw "Version invalida '$Version' (se esperaba semver x.y.z)."
}

if (-not (Test-Path -LiteralPath $iconPath)) {
    throw "No se encontro el icono en $iconPath."
}

if (-not (Get-Command dotnet -ErrorAction SilentlyContinue)) {
    throw 'No se encontro dotnet en PATH.'
}

if (-not (Get-Command vpk -ErrorAction SilentlyContinue)) {
    throw 'No se encontro vpk en PATH. Ejecuta scripts/setup-toolchain.sh o instala vpk como herramienta global.'
}

Write-Host "==> Empaquetando CrossScore $Version para win-x64"

if (Test-Path -LiteralPath $publishDir) {
    Remove-Item -LiteralPath $publishDir -Recurse -Force
}
New-Item -ItemType Directory -Path $publishDir -Force | Out-Null
New-Item -ItemType Directory -Path $releasesDir -Force | Out-Null

Write-Host '==> dotnet publish (Release, win-x64, self-contained)'
& dotnet publish $appProject -c Release -r win-x64 --self-contained -p:Platform=x64 "-p:Version=$Version" -o $publishDir
if ($LASTEXITCODE -ne 0) {
    throw "dotnet publish fallo con codigo de salida $LASTEXITCODE."
}

$vpkArgs = @(
    'pack',
    '--packId', 'CrossScore',
    '--packVersion', $Version,
    '--packDir', $publishDir,
    '--mainExe', 'CrossScore.exe',
    '--packTitle', 'CrossScore',
    '--runtime', 'win-x64',
    '--icon', $iconPath,
    '--outputDir', $releasesDir
)

if (-not [string]::IsNullOrWhiteSpace($SignParams)) {
    $vpkArgs += @('--signParams', $SignParams)
}

Write-Host '==> vpk pack'
& vpk @vpkArgs
if ($LASTEXITCODE -ne 0) {
    throw "vpk pack fallo con codigo de salida $LASTEXITCODE."
}

if (-not (Test-Path -LiteralPath $setupExe)) {
    throw "No se genero el instalador esperado en $setupExe."
}
if (-not (Test-Path -LiteralPath $portableZip)) {
    throw "No se genero el paquete portable esperado en $portableZip."
}

$infoSetup = Get-Item -LiteralPath $setupExe
$infoPortable = Get-Item -LiteralPath $portableZip
Write-Host ("OK: instalador generado en {0} ({1:N1} MB)" -f $infoSetup.FullName, ($infoSetup.Length / 1MB))
Write-Host ("OK: portable generado en {0} ({1:N1} MB)" -f $infoPortable.FullName, ($infoPortable.Length / 1MB))
