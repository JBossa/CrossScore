<#
.SYNOPSIS
    Arnés de rendimiento reproducible: núcleo Rust vs Kotlin, app Windows y arranque Android.
.DESCRIPTION
    Ejecuta las mediciones sobre una copia aislada de la base de datos en `$env:TEMP\logros-bench`
    (nunca copia `secrets.bin` ni toca `%APPDATA%\logros`). Crea un worktree temporal de la revisión de Kotlin
    en `..\tracker-achievements-bench-main` y lo elimina siempre en un bloque `finally`.
.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts/bench/run.ps1 -Db "$env:APPDATA\logros\logros.db" -SkipApps -SkipAndroid
.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts/bench/run.ps1 -Synthetic 2000x30 -Runs 30 -SkipApps -SkipAndroid
#>
param(
    [string]$Db,
    [string]$Synthetic,
    [int]$Runs = 30,
    [int]$Warmup = 5,
    [int]$AppRuns = 10,
    [switch]$SkipApps,
    [switch]$SkipAndroid,
    [string]$AndroidSerial,
    [switch]$AllowPhysicalDevice
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$Inv = [System.Globalization.CultureInfo]::InvariantCulture
$Utf8NoBom = New-Object System.Text.UTF8Encoding($false)

function Write-Utf8NoBom {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][string]$Content
    )
    $parent = Split-Path -Parent $Path
    if (-not [string]::IsNullOrWhiteSpace($parent) -and -not (Test-Path -LiteralPath $parent)) {
        [void](New-Item -ItemType Directory -Path $parent -Force)
    }
    [System.IO.File]::WriteAllText($Path, $Content, $Utf8NoBom)
}

function Format-Num {
    param([double]$Value, [int]$Decimals = 2)
    return [string]::Format($Inv, "{0:F$Decimals}", $Value)
}

function Get-MetricStats {
    param([double[]]$Samples)
    if ($null -eq $Samples -or $Samples.Count -eq 0) {
        return [ordered]@{ median = 0.0; p95 = 0.0 }
    }
    $sorted = @($Samples | Sort-Object)
    $n = $sorted.Count
    if (($n % 2) -eq 1) {
        $median = [double]$sorted[[int][Math]::Floor($n / 2)]
    } else {
        $median = ([double]$sorted[($n / 2) - 1] + [double]$sorted[$n / 2]) / 2.0
    }
    $rank = [int][Math]::Ceiling(0.95 * $n) - 1
    if ($rank -lt 0) { $rank = 0 }
    if ($rank -ge $n) { $rank = $n - 1 }
    $p95 = [double]$sorted[$rank]
    return [ordered]@{
        median = [Math]::Round($median, 4)
        p95    = [Math]::Round($p95, 4)
    }
}

function Invoke-BestEffort {
    param([scriptblock]$Action)
    $prev = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        & $Action 2>$null | Out-Null
    } finally {
        $ErrorActionPreference = $prev
    }
}

function Remove-BenchWorktree {
    param(
        [Parameter(Mandatory = $true)][string]$RepoRoot,
        [Parameter(Mandatory = $true)][string]$WorktreePath
    )
    if (Test-Path -LiteralPath $WorktreePath) {
        Invoke-BestEffort { & git -C $RepoRoot worktree remove --force $WorktreePath }
    }
    if (Test-Path -LiteralPath $WorktreePath) {
        # En Windows, Gradle puede crear rutas > 260 caracteres bajo build/ que git no puede borrar.
        $longPath = "\\?\$WorktreePath"
        Invoke-BestEffort { & cmd.exe /c "rmdir /s /q ""$longPath""" }
    }
    if (Test-Path -LiteralPath $WorktreePath) {
        Remove-Item -LiteralPath $WorktreePath -Recurse -Force -ErrorAction SilentlyContinue
    }
    Invoke-BestEffort { & git -C $RepoRoot worktree prune }
}

function Resolve-LocalProperties {
    param(
        [string]$RepoRoot,
        [string]$TargetDir
    )
    $targetFile = Join-Path $TargetDir "local.properties"
    if (Test-Path -LiteralPath $targetFile) {
        return
    }

    $candidates = @(
        (Join-Path $RepoRoot "apps\android\local.properties"),
        (Join-Path $RepoRoot "local.properties")
    )

    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $gitCommon = (& git -C $RepoRoot rev-parse --git-common-dir 2>$null)
        $gitRc = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevEap
    }
    if ($gitRc -eq 0 -and -not [string]::IsNullOrWhiteSpace($gitCommon)) {
        $gitCommonFull = $gitCommon.Trim()
        if (-not [System.IO.Path]::IsPathRooted($gitCommonFull)) {
            $gitCommonFull = [System.IO.Path]::GetFullPath((Join-Path $RepoRoot $gitCommonFull))
        }
        $mainRepoDir = Split-Path -Parent $gitCommonFull
        $candidates += (Join-Path $mainRepoDir "apps\android\local.properties")
        $candidates += (Join-Path $mainRepoDir "local.properties")
    }

    foreach ($cand in $candidates) {
        if (Test-Path -LiteralPath $cand) {
            Copy-Item -LiteralPath $cand -Destination $targetFile -Force
            return
        }
    }

    $sdkCandidates = @()
    if (-not [string]::IsNullOrWhiteSpace($env:ANDROID_HOME)) { $sdkCandidates += $env:ANDROID_HOME }
    if (-not [string]::IsNullOrWhiteSpace($env:ANDROID_SDK_ROOT)) { $sdkCandidates += $env:ANDROID_SDK_ROOT }
    if (-not [string]::IsNullOrWhiteSpace($env:LOCALAPPDATA)) {
        $sdkCandidates += (Join-Path $env:LOCALAPPDATA "Android\Sdk")
    }
    foreach ($sdk in $sdkCandidates) {
        if (Test-Path -LiteralPath $sdk) {
            $escaped = $sdk.Replace("\", "/").Replace(":", "\:")
            Write-Utf8NoBom -Path $targetFile -Content "sdk.dir=$escaped`n"
            return
        }
    }
}

function Get-ProcessTreeIds {
    param([int]$RootPid)
    $all = @(Get-CimInstance -ClassName Win32_Process -Property ProcessId, ParentProcessId -ErrorAction SilentlyContinue)
    $byParent = @{}
    foreach ($p in $all) {
        $ppid = [int]$p.ParentProcessId
        if (-not $byParent.ContainsKey($ppid)) {
            $byParent[$ppid] = New-Object System.Collections.Generic.List[int]
        }
        $byParent[$ppid].Add([int]$p.ProcessId)
    }

    $visited = New-Object System.Collections.Generic.HashSet[int]
    $queue = New-Object System.Collections.Generic.Queue[int]
    [void]$visited.Add($RootPid)
    $queue.Enqueue($RootPid)

    while ($queue.Count -gt 0) {
        $curr = $queue.Dequeue()
        if ($byParent.ContainsKey($curr)) {
            foreach ($child in $byParent[$curr]) {
                if ($visited.Add($child)) {
                    $queue.Enqueue($child)
                }
            }
        }
    }

    return @($visited)
}

function Measure-DesktopApp {
    param(
        [Parameter(Mandatory = $true)][string]$ExePath,
        [Parameter(Mandatory = $true)][string]$AppDataDir,
        [Parameter(Mandatory = $true)][int]$Iterations,
        [Parameter(Mandatory = $true)][string]$Label
    )

    if (-not (Test-Path -LiteralPath $ExePath)) {
        throw "Ejecutable no encontrado para ${Label}: $ExePath"
    }

    $startupSamples = New-Object System.Collections.Generic.List[double]
    $wsSamples = New-Object System.Collections.Generic.List[double]
    $privSamples = New-Object System.Collections.Generic.List[double]

    for ($i = 1; $i -le $Iterations; $i++) {
        Write-Host "[$Label] Ejecucion $i/$Iterations..."
        $psi = New-Object System.Diagnostics.ProcessStartInfo
        $psi.FileName = $ExePath
        $psi.WorkingDirectory = Split-Path -Parent $ExePath
        $psi.UseShellExecute = $false
        $psi.EnvironmentVariables["APPDATA"] = $AppDataDir

        $sw = [System.Diagnostics.Stopwatch]::StartNew()
        $proc = [System.Diagnostics.Process]::Start($psi)
        if ($null -eq $proc) {
            throw "No se pudo lanzar $ExePath"
        }

        $windowProc = $null
        try {
            $deadline = [DateTime]::UtcNow.AddSeconds(60)
            while ([DateTime]::UtcNow -lt $deadline) {
                $proc.Refresh()
                if (-not $proc.HasExited -and $proc.MainWindowHandle -ne [IntPtr]::Zero -and -not [string]::IsNullOrWhiteSpace($proc.MainWindowTitle)) {
                    $startupMs = $sw.Elapsed.TotalMilliseconds
                    $windowProc = $proc
                    break
                }

                $childIds = @(Get-ProcessTreeIds -RootPid $proc.Id | Where-Object { $_ -ne $proc.Id })
                foreach ($childId in $childIds) {
                    $child = Get-Process -Id $childId -ErrorAction SilentlyContinue
                    if ($null -eq $child) { continue }

                    try {
                        if ($child.MainWindowHandle -ne [IntPtr]::Zero -and -not [string]::IsNullOrWhiteSpace($child.MainWindowTitle)) {
                            $startupMs = $sw.Elapsed.TotalMilliseconds
                            $windowProc = $child
                            break
                        }
                    } catch [System.InvalidOperationException] {
                        # El hijo pudo cerrarse entre la enumeracion y la lectura.
                    } finally {
                        if ($null -eq $windowProc) { $child.Dispose() }
                    }
                }
                if ($null -ne $windowProc) { break }
                if ($proc.HasExited -and $childIds.Count -eq 0) {
                    throw "$Label termino inesperadamente antes de mostrar ventana (codigo $($proc.ExitCode))"
                }
                Start-Sleep -Milliseconds 10
            }

            if ($null -eq $windowProc) {
                throw "$Label no mostro ventana principal en 60 s"
            }

            $startupSamples.Add($startupMs)

            # Espera 10 s en reposo antes de muestrear memoria (incluyendo WebView2 / hijos).
            Start-Sleep -Seconds 10

            $treeIds = Get-ProcessTreeIds -RootPid $proc.Id
            [long]$totalWs = 0
            [long]$totalPriv = 0
            foreach ($pidVal in $treeIds) {
                try {
                    $pObj = [System.Diagnostics.Process]::GetProcessById($pidVal)
                    $pObj.Refresh()
                    $totalWs += $pObj.WorkingSet64
                    $totalPriv += $pObj.PrivateMemorySize64
                } catch {
                    # El proceso hijo pudo cerrarse entre la enumeracion y la lectura.
                }
            }

            $wsSamples.Add($totalWs / 1MB)
            $privSamples.Add($totalPriv / 1MB)
        } finally {
            if ($null -ne $windowProc) {
                try {
                    [void]$windowProc.CloseMainWindow()
                    if ($windowProc -ne $proc) { [void]$windowProc.WaitForExit(5000) }
                } catch {
                    # Ignora errores al cerrar un proceso ya terminado.
                } finally {
                    if ($windowProc -ne $proc) { $windowProc.Dispose() }
                }
            }
            try {
                if (-not $proc.HasExited) {
                    if (-not $proc.WaitForExit(5000)) {
                        $proc.Kill()
                        [void]$proc.WaitForExit(3000)
                    }
                }
            } catch {
                # Ignora errores al cerrar un proceso ya terminado.
            }
            # Limpia procesos hijo rezagados si quedaran.
            $remainingIds = Get-ProcessTreeIds -RootPid $proc.Id
            foreach ($pidVal in $remainingIds) {
                if ($pidVal -ne $proc.Id) {
                    try { Stop-Process -Id $pidVal -Force -ErrorAction SilentlyContinue } catch {}
                }
            }
            $proc.Dispose()
        }

        Start-Sleep -Milliseconds 500
    }

    $startupStats = Get-MetricStats -Samples ($startupSamples.ToArray())
    $wsStats = Get-MetricStats -Samples ($wsSamples.ToArray())
    $privStats = Get-MetricStats -Samples ($privSamples.ToArray())

    return [ordered]@{
        startup_ms     = [ordered]@{ median_ms = $startupStats.median; p95_ms = $startupStats.p95 }
        working_set_mb = [ordered]@{ median_mb = $wsStats.median; p95_mb = $wsStats.p95 }
        private_mem_mb = [ordered]@{ median_mb = $privStats.median; p95_mb = $privStats.p95 }
    }
}

function Test-AndroidEmulator {
    param([string]$Serial)

    if ($Serial -cnotlike 'emulator-*') {
        return $false
    }
    $ErrorActionPreference = 'Continue'
    foreach ($property in @('ro.kernel.qemu', 'ro.boot.qemu')) {
        $value = & adb -s $Serial shell getprop $property 2>$null
        if ($LASTEXITCODE -eq 0 -and [string]$value -eq '1') {
            return $true
        }
    }
    return $false
}

function Get-ConnectedAndroidDevice {
    param([string]$Serial, [switch]$AllowPhysical)

    if ($null -eq (Get-Command adb -ErrorAction SilentlyContinue)) {
        return $null
    }
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $lines = @(& adb devices 2>$null)
        $adbRc = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevEap
    }
    if ($adbRc -ne 0) {
        return $null
    }
    foreach ($line in $lines) {
        if ($line -notmatch '^(\S+)\s+device\s*$') {
            continue
        }
        $device = $Matches[1]
        if ($Serial -and $device -cne $Serial) {
            continue
        }
        if (Test-AndroidEmulator -Serial $device) {
            Write-Host "==> Emulador Android verificado ($device)."
            return [pscustomobject]@{ Serial = $device; IsEmulator = $true }
        }
        if ($Serial -and $AllowPhysical) {
            Write-Warning "Dispositivo Android sin verificar como emulador ($device). El benchmark desinstalara dev.logros.android y borrara su base local, cuentas y otros datos."
            return [pscustomobject]@{ Serial = $device; IsEmulator = $false }
        }
    }
    return $null
}

function Reset-BenchDataDir {
    param(
        [Parameter(Mandatory = $true)][string]$BenchExe,
        [Parameter(Mandatory = $true)][string]$SourceDb,
        [Parameter(Mandatory = $true)][string]$DataDir
    )
    $logrosDir = Join-Path $DataDir "logros"
    if (Test-Path -LiteralPath $DataDir) {
        Remove-Item -LiteralPath $DataDir -Recurse -Force
    }
    [void](New-Item -ItemType Directory -Path $logrosDir -Force)

    # Copia consistente (VACUUM INTO / WAL-safe) de SOLO logros.db; nunca secrets.bin.
    $destDb = Join-Path $logrosDir "logros.db"
    & $BenchExe --copy-db $SourceDb --out $destDb | Out-Host
    if ($LASTEXITCODE -ne 0) {
        throw "No se pudo crear copia consistente de $SourceDb en $destDb"
    }

    $secretsCheck = Join-Path $logrosDir "secrets.bin"
    if (Test-Path -LiteralPath $secretsCheck) {
        Remove-Item -LiteralPath $secretsCheck -Force
    }

    & $BenchExe --set-sync-manual $destDb | Out-Host
    if ($LASTEXITCODE -ne 0) {
        throw "No se pudo fijar sync.interval = MANUAL en $destDb"
    }
    return $destDb
}

function Resolve-AndroidSdkDir {
    param(
        [string]$RepoRoot,
        [string]$ExtraGradleRoot
    )
    $propFiles = @()
    if (-not [string]::IsNullOrWhiteSpace($ExtraGradleRoot)) {
        $propFiles += (Join-Path $ExtraGradleRoot "local.properties")
    }
    if (-not [string]::IsNullOrWhiteSpace($RepoRoot)) {
        $propFiles += (Join-Path $RepoRoot "apps\android\local.properties")
        $propFiles += (Join-Path $RepoRoot "local.properties")
        $prevEap = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        try {
            $gitCommon = (& git -C $RepoRoot rev-parse --git-common-dir 2>$null)
            $gitRc = $LASTEXITCODE
        } finally {
            $ErrorActionPreference = $prevEap
        }
        if ($gitRc -eq 0 -and -not [string]::IsNullOrWhiteSpace($gitCommon)) {
            $gitCommonFull = $gitCommon.Trim()
            if (-not [System.IO.Path]::IsPathRooted($gitCommonFull)) {
                $gitCommonFull = [System.IO.Path]::GetFullPath((Join-Path $RepoRoot $gitCommonFull))
            }
            $mainRepoDir = Split-Path -Parent $gitCommonFull
            $propFiles += (Join-Path $mainRepoDir "apps\android\local.properties")
            $propFiles += (Join-Path $mainRepoDir "local.properties")
        }
    }

    foreach ($pf in $propFiles) {
        if (Test-Path -LiteralPath $pf) {
            foreach ($line in (Get-Content -LiteralPath $pf)) {
                if ($line -match "^\s*sdk\.dir\s*=\s*(.+)$") {
                    $raw = $Matches[1].Trim()
                    $unescaped = $raw.Replace("\:", ":").Replace("\\", "\").Replace("/", "\")
                    if (Test-Path -LiteralPath $unescaped) {
                        return $unescaped
                    }
                }
            }
        }
    }

    $envCandidates = @()
    if (-not [string]::IsNullOrWhiteSpace($env:ANDROID_HOME)) { $envCandidates += $env:ANDROID_HOME }
    if (-not [string]::IsNullOrWhiteSpace($env:ANDROID_SDK_ROOT)) { $envCandidates += $env:ANDROID_SDK_ROOT }
    if (-not [string]::IsNullOrWhiteSpace($env:LOCALAPPDATA)) {
        $envCandidates += (Join-Path $env:LOCALAPPDATA "Android\Sdk")
    }
    foreach ($sdk in $envCandidates) {
        if (Test-Path -LiteralPath $sdk) {
            return $sdk
        }
    }
    return $null
}

function Resolve-ApkSigner {
    param([string]$SdkDir)
    if ([string]::IsNullOrWhiteSpace($SdkDir)) {
        return $null
    }
    $btDir = Join-Path $SdkDir "build-tools"
    if (-not (Test-Path -LiteralPath $btDir)) {
        return $null
    }
    $versions = @(Get-ChildItem -LiteralPath $btDir -Directory | Sort-Object {
        $parsed = $null
        if ([Version]::TryParse($_.Name, [ref]$parsed)) { $parsed } else { [Version]"0.0.0" }
    } -Descending)
    foreach ($v in $versions) {
        foreach ($exe in @("apksigner.bat", "apksigner")) {
            $cand = Join-Path $v.FullName $exe
            if (Test-Path -LiteralPath $cand) {
                return $cand
            }
        }
    }
    return $null
}

function Resolve-Keytool {
    $cmd = Get-Command keytool -ErrorAction SilentlyContinue
    if ($null -ne $cmd) {
        return $cmd.Source
    }
    if (-not [string]::IsNullOrWhiteSpace($env:JAVA_HOME)) {
        $cand = Join-Path $env:JAVA_HOME "bin\keytool.exe"
        if (Test-Path -LiteralPath $cand) { return $cand }
    }
    $javaCmd = Get-Command java -ErrorAction SilentlyContinue
    if ($null -ne $javaCmd) {
        $cand = Join-Path (Split-Path -Parent $javaCmd.Source) "keytool.exe"
        if (Test-Path -LiteralPath $cand) { return $cand }
    }
    return $null
}

function Ensure-DebugKeystore {
    $userHome = if (-not [string]::IsNullOrWhiteSpace($env:USERPROFILE)) { $env:USERPROFILE } else { $HOME }
    $androidDir = Join-Path $userHome ".android"
    $keystore = Join-Path $androidDir "debug.keystore"
    if (Test-Path -LiteralPath $keystore) {
        return $keystore
    }
    $keytool = Resolve-Keytool
    if ($null -eq $keytool) {
        throw "No existe $keystore y no se encontro keytool para crearlo."
    }
    if (-not (Test-Path -LiteralPath $androidDir)) {
        [void](New-Item -ItemType Directory -Path $androidDir -Force)
    }
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $ktOut = @(& $keytool -genkeypair -v `
            -keystore $keystore `
            -storepass android `
            -alias androiddebugkey `
            -keypass android `
            -keyalg RSA `
            -keysize 2048 `
            -validity 10000 `
            -dname "CN=Android Debug,O=Android,C=US" 2>&1)
        $ktRc = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevEap
    }
    if ($ktRc -ne 0 -or -not (Test-Path -LiteralPath $keystore)) {
        throw "keytool fallo al crear ${keystore}: $($ktOut -join ' ')"
    }
    return $keystore
}

function Test-ApkVerified {
    param(
        [Parameter(Mandatory = $true)][string]$ApkSigner,
        [Parameter(Mandatory = $true)][string]$ApkPath
    )
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        & $ApkSigner verify $ApkPath 2>&1 | Out-Null
        return ($LASTEXITCODE -eq 0)
    } finally {
        $ErrorActionPreference = $prevEap
    }
}

function Ensure-SignedApk {
    param(
        [Parameter(Mandatory = $true)][string]$ApkPath,
        [Parameter(Mandatory = $true)][string]$SignedOutputPath,
        [Parameter(Mandatory = $true)][string]$ApkSigner,
        [Parameter(Mandatory = $true)][string]$Label
    )
    if (-not (Test-Path -LiteralPath $ApkPath)) {
        throw "APK no encontrado ($Label): $ApkPath"
    }
    if (Test-ApkVerified -ApkSigner $ApkSigner -ApkPath $ApkPath) {
        return $ApkPath
    }

    Write-Host "[Android/$Label] APK sin firma valida; firmando con debug.keystore..."
    $keystore = Ensure-DebugKeystore
    $parent = Split-Path -Parent $SignedOutputPath
    if (-not [string]::IsNullOrWhiteSpace($parent) -and -not (Test-Path -LiteralPath $parent)) {
        [void](New-Item -ItemType Directory -Path $parent -Force)
    }
    if (Test-Path -LiteralPath $SignedOutputPath) {
        Remove-Item -LiteralPath $SignedOutputPath -Force
    }

    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $signOut = @(& $ApkSigner sign `
            --ks $keystore `
            --ks-key-alias androiddebugkey `
            --ks-pass pass:android `
            --key-pass pass:android `
            --out $SignedOutputPath `
            $ApkPath 2>&1)
        $signRc = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevEap
    }
    if ($signRc -ne 0 -or -not (Test-Path -LiteralPath $SignedOutputPath)) {
        throw "apksigner sign fallo ($Label): $($signOut -join ' ')"
    }
    if (-not (Test-ApkVerified -ApkSigner $ApkSigner -ApkPath $SignedOutputPath)) {
        throw "apksigner verify fallo tras firmar ($Label): $SignedOutputPath"
    }
    return $SignedOutputPath
}

function Measure-AndroidApk {
    param(
        [Parameter(Mandatory = $true)][string]$DeviceId,
        [Parameter(Mandatory = $true)][string]$ApkPath,
        [Parameter(Mandatory = $true)][int]$Iterations,
        [Parameter(Mandatory = $true)][string]$Label
    )

    Write-Host "[Android/$Label] Desinstalando version previa..."
    Invoke-BestEffort { & adb -s $DeviceId uninstall dev.logros.android }

    Write-Host "[Android/$Label] Instalando $ApkPath..."
    & adb -s $DeviceId install -r $ApkPath | Out-Host
    if ($LASTEXITCODE -ne 0) {
        throw "Error instalando APK ($Label): $ApkPath"
    }

    # Iteracion 0 = calentamiento (dexopt) descartado; 1..Iterations = mediciones con instalacion vacia.
    $samples = New-Object System.Collections.Generic.List[double]
    for ($i = 0; $i -le $Iterations; $i++) {
        & adb -s $DeviceId shell pm clear dev.logros.android | Out-Null
        if ($LASTEXITCODE -ne 0) {
            throw "Error ejecutando pm clear ($Label) en iteracion $i"
        }
        & adb -s $DeviceId shell am force-stop dev.logros.android | Out-Null
        if ($LASTEXITCODE -ne 0) {
            throw "Error ejecutando am force-stop ($Label) en iteracion $i"
        }
        Start-Sleep -Milliseconds 500
        $out = @(& adb -s $DeviceId shell am start -W -n "dev.logros.android/.MainActivity")
        if ($LASTEXITCODE -ne 0) {
            throw "Error lanzando actividad Android ($Label) en iteracion $i"
        }
        $joined = $out -join "`n"
        if ($joined -match "TotalTime:\s*(\d+)") {
            $totalTime = [double]$Matches[1]
            if ($i -eq 0) {
                Write-Host "[Android/$Label] Calentamiento (dexopt) descartado: ${totalTime} ms"
            } else {
                $samples.Add($totalTime)
            }
        } else {
            throw "No se encontro TotalTime en salida de am start -W ($Label): $joined"
        }
    }

    $stats = Get-MetricStats -Samples ($samples.ToArray())
    return [ordered]@{
        cold_start_ms = [ordered]@{ median_ms = $stats.median; p95_ms = $stats.p95 }
    }
}

function Get-DeltaInfo {
    param(
        [Nullable[double]]$KotlinMed,
        [Nullable[double]]$RustMed
    )
    if ($null -eq $KotlinMed -or $null -eq $RustMed) {
        return [ordered]@{ delta_text = "—"; status = "Referencia" }
    }
    if ($KotlinMed -le 0.0) {
        return [ordered]@{ delta_text = "0.0%"; status = "OK" }
    }
    $pct = (($RustMed - $KotlinMed) / $KotlinMed) * 100.0
    $sign = if ($pct -ge 0.0) { "+" } else { "" }
    $deltaText = "$sign$(Format-Num -Value $pct -Decimals 1)%"
    $status = if ($pct -gt 10.0) { "REGRESION (>10%)" } else { "OK" }
    return [ordered]@{ delta_text = $deltaText; status = $status }
}

# ---------------------------------------------------------------------------
# Validacion inicial y rutas
# ---------------------------------------------------------------------------

if ([string]::IsNullOrWhiteSpace($Db) -and [string]::IsNullOrWhiteSpace($Synthetic)) {
    throw "Debe especificar -Db <ruta> o -Synthetic <NxM> (ej. -Synthetic 2000x30)."
}
if ($Runs -lt 1) { throw "-Runs debe ser >= 1" }
if ($Warmup -lt 0) { throw "-Warmup debe ser >= 0" }
if ($AppRuns -lt 1) { throw "-AppRuns debe ser >= 1" }

$scriptDir = $PSScriptRoot
$repoRoot = [System.IO.Path]::GetFullPath((Join-Path $scriptDir "..\.."))
$outDir = Join-Path $scriptDir "out"
if (-not (Test-Path -LiteralPath $outDir)) {
    [void](New-Item -ItemType Directory -Path $outDir -Force)
}

$benchTempRoot = Join-Path $env:TEMP "logros-bench"
$dataDir = Join-Path $benchTempRoot "data"
if (-not (Test-Path -LiteralPath $benchTempRoot)) {
    [void](New-Item -ItemType Directory -Path $benchTempRoot -Force)
}

# 1. Compilar logros-bench en release
Write-Host "==> Compilando logros-bench (release)..."
Push-Location (Join-Path $repoRoot "core")
try {
    & cargo build --release -p logros-bench
    if ($LASTEXITCODE -ne 0) { throw "cargo build --release -p logros-bench fallo" }
} finally {
    Pop-Location
}

$benchExe = Join-Path $repoRoot "core\target\release\logros-bench.exe"
if (-not (Test-Path -LiteralPath $benchExe)) {
    throw "No se encontro $benchExe tras compilar logros-bench"
}

# Resolver o generar BD fuente
$dbLabel = ""
if (-not [string]::IsNullOrWhiteSpace($Synthetic)) {
    $sourceDb = Join-Path $benchTempRoot "synthetic-$Synthetic.db"
    Write-Host "==> Generando BD sintetica $Synthetic en $sourceDb..."
    & $benchExe --synthetic $Synthetic --db $sourceDb --generate-only
    if ($LASTEXITCODE -ne 0) { throw "Fallo la generacion de la BD sintetica $Synthetic" }
    $dbLabel = "synthetic:$Synthetic"
} else {
    $sourceDb = [System.IO.Path]::GetFullPath($Db)
    if (-not (Test-Path -LiteralPath $sourceDb)) {
        throw "La base de datos no existe: $sourceDb"
    }
    $dbLabel = $sourceDb
}

# Copia consistente (WAL-safe) de SOLO logros.db (nunca secrets.bin) con sync.interval = MANUAL.
Write-Host "==> Preparando copia aislada de BD con sync.interval = MANUAL..."
$benchDbPath = Reset-BenchDataDir -BenchExe $benchExe -SourceDb $sourceDb -DataDir $dataDir

# 2. Medicion del nucleo Rust
$rustJsonPath = Join-Path $outDir "rust.json"
Write-Host "==> Ejecutando logros-bench (Rust, runs=$Runs, warmup=$Warmup)..."
& $benchExe --db $benchDbPath --runs $Runs --warmup $Warmup --out $rustJsonPath
if ($LASTEXITCODE -ne 0) { throw "logros-bench fallo" }
$rustReport = Get-Content -LiteralPath $rustJsonPath -Raw -Encoding UTF8 | ConvertFrom-Json

# 3. Worktree temporal de la revisión de Kotlin usada para las mediciones originales.
$kotlinRevision = "c830446ab7d3fbf3121bffe071f1968c344de54d"
$mainWorktree = Join-Path (Split-Path -Parent $repoRoot) "tracker-achievements-bench-main"
$kotlinJsonPath = Join-Path $outDir "kotlin.json"
$kotlinReport = $null
$windowsAppResults = $null
$androidResults = $null
$androidBranchApk = $null
$androidDevice = $null

try {
    if (Test-Path -LiteralPath $mainWorktree) {
        Write-Host "==> Limpiando worktree residual previo en $mainWorktree..."
        Remove-BenchWorktree -RepoRoot $repoRoot -WorktreePath $mainWorktree
    }

    Write-Host "==> Creando worktree temporal de Kotlin ($kotlinRevision) en $mainWorktree..."
    & git -C $repoRoot worktree add --detach $mainWorktree $kotlinRevision
    if ($LASTEXITCODE -ne 0) { throw "No se pudo preparar la revision $kotlinRevision. Si el clon es superficial, ejecuta git fetch --unshallow." }

    # El proyecto Gradle de Kotlin está en la raíz. También admite apps/android.
    $mainGradleRoot = $mainWorktree
    if (-not (Test-Path -LiteralPath (Join-Path $mainGradleRoot "settings.gradle.kts"))) {
        $altRoot = Join-Path $mainWorktree "apps\android"
        if (Test-Path -LiteralPath (Join-Path $altRoot "settings.gradle.kts")) {
            $mainGradleRoot = $altRoot
        } else {
            throw "No se encontro settings.gradle.kts en el worktree de Kotlin"
        }
    }

    Resolve-LocalProperties -RepoRoot $repoRoot -TargetDir $mainGradleRoot

    $mainDesktopDir = Join-Path $mainGradleRoot "desktopApp"
    $benchKtDestDir = Join-Path $mainDesktopDir "src\jvmMain\kotlin\dev\logros\bench"
    if (-not (Test-Path -LiteralPath $benchKtDestDir)) {
        [void](New-Item -ItemType Directory -Path $benchKtDestDir -Force)
    }
    Copy-Item -LiteralPath (Join-Path $scriptDir "kotlin\BenchMain.kt") `
              -Destination (Join-Path $benchKtDestDir "BenchMain.kt") -Force

    # Anade dependencias de compilacion necesarias y tarea JavaExec temporal en el worktree descartable.
    $desktopBuildFile = Join-Path $mainDesktopDir "build.gradle.kts"
    $originalBuild = [System.IO.File]::ReadAllText($desktopBuildFile, $Utf8NoBom)
    if (-not $SkipApps) {
        # El runtime de Compose necesita java.net.http para inicializar Ktor.
        $nativeDistributions = [regex]::Match($originalBuild, '(?m)^([ \t]*)nativeDistributions[ \t]*\{')
        if (-not $nativeDistributions.Success) {
            throw "No se encontro el bloque 'nativeDistributions {' en $desktopBuildFile."
        }
        if ($originalBuild -notmatch '(?m)^\s*includeAllModules\s*=') {
            $indent = $nativeDistributions.Groups[1].Value + '    '
            $originalBuild = $originalBuild.Insert($nativeDistributions.Index + $nativeDistributions.Length,
                "`n${indent}includeAllModules = true")
        }
    }
    $benchGradleAddon = @"

// --- Inyectado temporalmente por scripts/bench/run.ps1 (worktree descartable) ---
kotlin {
    sourceSets {
        jvmMain.dependencies {
            implementation(libs.sqldelight.sqlite.driver)
            implementation(libs.kotlinx.datetime)
        }
    }
}

tasks.register<JavaExec>("runBench") {
    group = "verification"
    val jvmMain = kotlin.jvm().compilations.getByName("main")
    classpath = jvmMain.runtimeDependencyFiles + jvmMain.output.allOutputs
    mainClass.set("dev.logros.bench.BenchMainKt")
    val dbProp = providers.gradleProperty("benchDb").orNull
    val runsProp = providers.gradleProperty("benchRuns").orNull
    val warmupProp = providers.gradleProperty("benchWarmup").orNull
    val outProp = providers.gradleProperty("benchOut").orNull
    val cli = mutableListOf<String>()
    if (!dbProp.isNullOrBlank()) { cli += listOf("--db", dbProp) }
    if (!runsProp.isNullOrBlank()) { cli += listOf("--runs", runsProp) }
    if (!warmupProp.isNullOrBlank()) { cli += listOf("--warmup", warmupProp) }
    if (!outProp.isNullOrBlank()) { cli += listOf("--out", outProp) }
    args(cli)
}
"@
    Write-Utf8NoBom -Path $desktopBuildFile -Content ($originalBuild + $benchGradleAddon)

    $gradlewMain = Join-Path $mainGradleRoot "gradlew.bat"
    Write-Host "==> Ejecutando BenchMain.kt (Kotlin, runs=$Runs, warmup=$Warmup)..."
    Push-Location $mainGradleRoot
    try {
        & $gradlewMain --no-daemon :desktopApp:runBench `
            "-PbenchDb=$benchDbPath" `
            "-PbenchRuns=$Runs" `
            "-PbenchWarmup=$Warmup" `
            "-PbenchOut=$kotlinJsonPath"
        if ($LASTEXITCODE -ne 0) { throw "Gradle :desktopApp:runBench fallo" }
    } finally {
        Pop-Location
    }

    $kotlinReport = Get-Content -LiteralPath $kotlinJsonPath -Raw -Encoding UTF8 | ConvertFrom-Json

    # 4. Capa app (Windows)
    if (-not $SkipApps) {
        Write-Host "==> Preparando capa app Windows (AppRuns=$AppRuns)..."
        $winuiExe = Join-Path $repoRoot "dist\windows\publish\CrossScore.exe"
        if (-not (Test-Path -LiteralPath $winuiExe)) {
            $winuiPublishDir = Join-Path $benchTempRoot "winui-publish"
            Write-Host "==> Publicando WinUI Release en $winuiPublishDir..."
            $appCsproj = Join-Path $repoRoot "apps\windows\src\Logros.App\Logros.App.csproj"
            & dotnet publish $appCsproj -c Release -r win-x64 --self-contained true -p:Platform=x64 -o $winuiPublishDir
            if ($LASTEXITCODE -ne 0) { throw "dotnet publish Release fallo" }
            $winuiExe = Join-Path $winuiPublishDir "CrossScore.exe"
        }

        Write-Host "==> Construyendo distribuible Compose desktopApp en el worktree de Kotlin..."
        Push-Location $mainGradleRoot
        try {
            & $gradlewMain --no-daemon :desktopApp:createDistributable
            if ($LASTEXITCODE -ne 0) { throw "Gradle :desktopApp:createDistributable fallo" }
        } finally {
            Pop-Location
        }

        $distRoot = Join-Path $mainDesktopDir "build\compose\binaries\main\app"
        $desktopExeItem = Get-ChildItem -LiteralPath $distRoot -Filter "logros.exe" -Recurse -File | Select-Object -First 1
        if ($null -eq $desktopExeItem) {
            throw "No se encontro ejecutable logros.exe en $distRoot"
        }
        $desktopExe = $desktopExeItem.FullName

        # Regenera la copia de datos antes de cada app para que ninguna herede archivos de la otra.
        Write-Host "==> Regenerando copia aislada de BD para Kotlin desktopApp..."
        [void](Reset-BenchDataDir -BenchExe $benchExe -SourceDb $sourceDb -DataDir $dataDir)
        $kotlinAppMetrics = Measure-DesktopApp -ExePath $desktopExe -AppDataDir $dataDir -Iterations $AppRuns -Label "Kotlin desktopApp"

        Write-Host "==> Regenerando copia aislada de BD para WinUI Rust..."
        [void](Reset-BenchDataDir -BenchExe $benchExe -SourceDb $sourceDb -DataDir $dataDir)
        $rustAppMetrics = Measure-DesktopApp -ExePath $winuiExe -AppDataDir $dataDir -Iterations $AppRuns -Label "WinUI Rust"

        $windowsAppResults = [ordered]@{
            kotlin = $kotlinAppMetrics
            rust   = $rustAppMetrics
        }
    }

    # 5. Capa Android (si hay un destino autorizado y no se paso -SkipAndroid)
    if (-not $SkipAndroid) {
        $androidTarget = Get-ConnectedAndroidDevice -Serial $AndroidSerial -AllowPhysical:$AllowPhysicalDevice
        if ($null -eq $androidTarget) {
            Write-Warning "No hay un emulador Android verificado que coincida con la seleccion. Se omite Android. Para un dispositivo fisico se requieren -AndroidSerial y -AllowPhysicalDevice."
        } else {
            $androidDevice = $androidTarget.Serial
            $signedMainApk = $null
            $signedBranchApk = $null
            $androidReady = $false

            try {
                $sdkDir = Resolve-AndroidSdkDir -RepoRoot $repoRoot -ExtraGradleRoot $mainGradleRoot
                $apkSigner = Resolve-ApkSigner -SdkDir $sdkDir
                if ($null -eq $apkSigner) {
                    throw "No se encontro apksigner en build-tools del SDK Android ('$sdkDir')."
                }

                Write-Host "==> Dispositivo Android detectado ($androidDevice); compilando APKs release..."
                Push-Location $mainGradleRoot
                try {
                    & $gradlewMain --no-daemon :androidApp:assembleRelease
                    if ($LASTEXITCODE -ne 0) { throw "Gradle de Kotlin :androidApp:assembleRelease fallo" }
                } finally {
                    Pop-Location
                }
                $mainApkItem = Get-ChildItem -LiteralPath (Join-Path $mainGradleRoot "androidApp\build\outputs\apk\release") -Filter "*.apk" -File | Select-Object -First 1
                if ($null -eq $mainApkItem) { throw "No se encontro APK release en el worktree de Kotlin" }

                $branchAndroidRoot = Join-Path $repoRoot "apps\android"
                Resolve-LocalProperties -RepoRoot $repoRoot -TargetDir $branchAndroidRoot
                $gradlewBranch = Join-Path $branchAndroidRoot "gradlew.bat"
                Push-Location $branchAndroidRoot
                try {
                    & $gradlewBranch --no-daemon :androidApp:assembleRelease
                    if ($LASTEXITCODE -ne 0) { throw "Gradle rama :androidApp:assembleRelease fallo" }
                } finally {
                    Pop-Location
                }
                $branchApkItem = Get-ChildItem -LiteralPath (Join-Path $branchAndroidRoot "androidApp\build\outputs\apk\release") -Filter "*.apk" -File | Select-Object -First 1
                if ($null -eq $branchApkItem) { throw "No se encontro APK release en la rama actual" }

                # Firmar y verificar AMBOS APKs antes de desinstalar nada del dispositivo.
                $signedDir = Join-Path $benchTempRoot "apk-signed"
                $signedMainApk = Ensure-SignedApk `
                    -ApkPath $mainApkItem.FullName `
                    -SignedOutputPath (Join-Path $signedDir "main-release-signed.apk") `
                    -ApkSigner $apkSigner `
                    -Label "Kotlin"
                $signedBranchApk = Ensure-SignedApk `
                    -ApkPath $branchApkItem.FullName `
                    -SignedOutputPath (Join-Path $signedDir "branch-release-signed.apk") `
                    -ApkSigner $apkSigner `
                    -Label "Rust rama"
                if ($androidTarget.IsEmulator -and -not (Test-AndroidEmulator -Serial $androidDevice)) {
                    throw "El emulador seleccionado ($androidDevice) ya no se puede verificar."
                }
                $androidBranchApk = $signedBranchApk
                $androidReady = $true
            } catch {
                Write-Warning "Capa Android omitida sin tocar el dispositivo: $($_.Exception.Message)"
            }

            if ($androidReady) {
                try {
                    $ktAndroid = Measure-AndroidApk -DeviceId $androidDevice -ApkPath $signedMainApk -Iterations $AppRuns -Label "Kotlin"
                    $rsAndroid = Measure-AndroidApk -DeviceId $androidDevice -ApkPath $signedBranchApk -Iterations $AppRuns -Label "Rust rama"
                    $androidResults = [ordered]@{
                        device = $androidDevice
                        kotlin = $ktAndroid
                        rust   = $rsAndroid
                    }
                } finally {
                    if ($androidTarget.IsEmulator -and -not (Test-AndroidEmulator -Serial $androidDevice)) {
                        Write-Warning "El emulador seleccionado ($androidDevice) ya no se puede verificar. Se omite la reinstalacion."
                    } elseif (-not [string]::IsNullOrWhiteSpace($androidBranchApk) -and (Test-Path -LiteralPath $androidBranchApk)) {
                        Write-Host "==> Reinstalando APK de la rama en $androidDevice..."
                        Invoke-BestEffort { & adb -s $androidDevice uninstall dev.logros.android }
                        $prevEap = $ErrorActionPreference
                        $ErrorActionPreference = "Continue"
                        try {
                            $reinstallOut = @(& adb -s $androidDevice install -r $androidBranchApk 2>&1)
                            $reinstallRc = $LASTEXITCODE
                        } finally {
                            $ErrorActionPreference = $prevEap
                        }
                        if ($reinstallRc -ne 0) {
                            Write-Warning "No se pudo reinstalar el APK de la rama ($androidBranchApk) en $androidDevice (codigo $reinstallRc): $($reinstallOut -join ' ')"
                        }
                    } else {
                        Write-Warning "No hay APK de la rama disponible para reinstalar en $androidDevice."
                    }
                }
            }
        }
    }
} finally {
    Write-Host "==> Limpiando worktree temporal y metadatos de git..."
    Remove-BenchWorktree -RepoRoot $repoRoot -WorktreePath $mainWorktree
}

# 6. Guardar results.json combinado y mostrar tabla Markdown
$combined = [ordered]@{
    generated_at = [DateTime]::UtcNow.ToString("o", $Inv)
    db           = $dbLabel
    db_size_bytes = (Get-Item -LiteralPath $benchDbPath).Length
    runs         = $Runs
    warmup       = $Warmup
    app_runs     = $AppRuns
    core         = [ordered]@{
        kotlin = $kotlinReport
        rust   = $rustReport
    }
    windows_app  = $windowsAppResults
    android      = $androidResults
}

$resultsPath = Join-Path $outDir "results.json"
$combinedJson = $combined | ConvertTo-Json -Depth 10
Write-Utf8NoBom -Path $resultsPath -Content ($combinedJson + "`n")

Write-Host ""
Write-Host "### Nucleo (ms) — runs=$Runs, warmup=$Warmup"
Write-Host ""
Write-Output "| Metrica | Kotlin med (ms) | Kotlin p95 (ms) | Rust med (ms) | Rust p95 (ms) | Delta med | Estado |"
Write-Output "|---|---:|---:|---:|---:|---:|---|"

$metricOrder = @(
    "open_migrate",
    "game_list",
    "game_detail_top20",
    "recent_unlocks_50",
    "stats_report",
    "unlock_stats",
    "database_stats"
)

foreach ($m in $metricOrder) {
    $ktProp = if ($null -ne $kotlinReport) { $kotlinReport.metrics.PSObject.Properties[$m] } else { $null }
    $rsProp = $rustReport.metrics.PSObject.Properties[$m]

    $ktMed = if ($null -ne $ktProp) { [double]$ktProp.Value.median_ms } else { $null }
    $ktP95 = if ($null -ne $ktProp) { [double]$ktProp.Value.p95_ms } else { $null }
    $rsMed = if ($null -ne $rsProp) { [double]$rsProp.Value.median_ms } else { $null }
    $rsP95 = if ($null -ne $rsProp) { [double]$rsProp.Value.p95_ms } else { $null }

    $ktMedText = if ($null -ne $ktMed) { Format-Num -Value $ktMed -Decimals 3 } else { "—" }
    $ktP95Text = if ($null -ne $ktP95) { Format-Num -Value $ktP95 -Decimals 3 } else { "—" }
    $rsMedText = if ($null -ne $rsMed) { Format-Num -Value $rsMed -Decimals 3 } else { "—" }
    $rsP95Text = if ($null -ne $rsP95) { Format-Num -Value $rsP95 -Decimals 3 } else { "—" }

    $delta = Get-DeltaInfo -KotlinMed $ktMed -RustMed $rsMed
    Write-Output "| ``$m`` | $ktMedText | $ktP95Text | $rsMedText | $rsP95Text | $($delta.delta_text) | $($delta.status) |"
}

if ($null -ne $windowsAppResults) {
    Write-Output ""
    Write-Output "### Capa app Windows — AppRuns=$AppRuns"
    Write-Output ""
    Write-Output "| Metrica | Kotlin med | Kotlin p95 | Rust med | Rust p95 | Delta med | Estado |"
    Write-Output "|---|---:|---:|---:|---:|---:|---|"

    $appRows = @(
        @{ Name = "app_startup (ms)"; KtMed = [double]$windowsAppResults.kotlin.startup_ms.median_ms; KtP95 = [double]$windowsAppResults.kotlin.startup_ms.p95_ms; RsMed = [double]$windowsAppResults.rust.startup_ms.median_ms; RsP95 = [double]$windowsAppResults.rust.startup_ms.p95_ms },
        @{ Name = "working_set_10s (MB)"; KtMed = [double]$windowsAppResults.kotlin.working_set_mb.median_mb; KtP95 = [double]$windowsAppResults.kotlin.working_set_mb.p95_mb; RsMed = [double]$windowsAppResults.rust.working_set_mb.median_mb; RsP95 = [double]$windowsAppResults.rust.working_set_mb.p95_mb },
        @{ Name = "private_mem_10s (MB)"; KtMed = [double]$windowsAppResults.kotlin.private_mem_mb.median_mb; KtP95 = [double]$windowsAppResults.kotlin.private_mem_mb.p95_mb; RsMed = [double]$windowsAppResults.rust.private_mem_mb.median_mb; RsP95 = [double]$windowsAppResults.rust.private_mem_mb.p95_mb }
    )
    foreach ($row in $appRows) {
        $delta = Get-DeltaInfo -KotlinMed $row.KtMed -RustMed $row.RsMed
        Write-Output "| ``$($row.Name)`` | $(Format-Num $row.KtMed 2) | $(Format-Num $row.KtP95 2) | $(Format-Num $row.RsMed 2) | $(Format-Num $row.RsP95 2) | $($delta.delta_text) | $($delta.status) |"
    }
}

if ($null -ne $androidResults) {
    Write-Output ""
    Write-Output "### Capa Android ($($androidResults.device)) — AppRuns=$AppRuns"
    Write-Output ""
    Write-Output "| Metrica | Kotlin med (ms) | Kotlin p95 (ms) | Rust med (ms) | Rust p95 (ms) | Delta med | Estado |"
    Write-Output "|---|---:|---:|---:|---:|---:|---|"

    $ktMed = [double]$androidResults.kotlin.cold_start_ms.median_ms
    $ktP95 = [double]$androidResults.kotlin.cold_start_ms.p95_ms
    $rsMed = [double]$androidResults.rust.cold_start_ms.median_ms
    $rsP95 = [double]$androidResults.rust.cold_start_ms.p95_ms
    $delta = Get-DeltaInfo -KotlinMed $ktMed -RustMed $rsMed
    Write-Output "| ``android_cold_start`` | $(Format-Num $ktMed 1) | $(Format-Num $ktP95 1) | $(Format-Num $rsMed 1) | $(Format-Num $rsP95 1) | $($delta.delta_text) | $($delta.status) |"
}

Write-Host ""
Write-Host "Resultados guardados en: $resultsPath"
