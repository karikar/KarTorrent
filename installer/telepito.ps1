<#
.SYNOPSIS
    KarTorrent telepítő: az APK-t az USB-n csatlakoztatott Android-telefonra telepíti (adb).

.DESCRIPTION
    Alapértelmezés: a dist\ mappa legújabb KarTorrent-*.apk fájlját telepíti (adb install -r,
    a meglévő beállítások megmaradnak).
    -Apk <útvonal> : megadott APK telepítése
    -Inditas       : telepítés után el is indítja az appot
    -Eltavolit     : eltávolítja az appot a telefonról (a beállításokkal együtt)

    A telefonon be kell kapcsolni az USB-hibakeresést, és el kell fogadni a gép kulcsát.

.EXAMPLE
    .\installer\telepito.ps1
    .\installer\telepito.ps1 -Apk C:\valami\KarTorrent.apk -Inditas
    .\installer\telepito.ps1 -Eltavolit
#>
param(
    [string]$Apk,
    [switch]$Inditas,
    [switch]$Eltavolit
)

$ErrorActionPreference = 'Stop'
$PackageName = 'hu.kartorrent'
$root = Split-Path $PSScriptRoot -Parent

# --- adb keresése ---
$candidates = @(Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe')
if ($env:ANDROID_HOME) { $candidates = @(Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe') + $candidates }
$adb = $candidates | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $adb) { $adb = (Get-Command adb -ErrorAction SilentlyContinue).Source }
if (-not $adb) { throw 'Nem található az adb (Android SDK platform-tools).' }

# --- Csatlakoztatott telefon ---
$devices = & $adb devices | Select-Object -Skip 1 | Where-Object { $_ -match "`tdevice$" }
if (-not $devices) {
    throw 'Nincs csatlakoztatott telefon (adb devices). Kapcsold be az USB-hibakeresést, és engedélyezd a gépet a telefonon.'
}

# --- Eltávolítás ---
if ($Eltavolit) {
    Write-Host "==> Eltávolítás a telefonról: $PackageName" -ForegroundColor Cyan
    & $adb uninstall $PackageName
    if ($LASTEXITCODE -ne 0) { throw 'Az eltávolítás nem sikerült (lehet, hogy nincs telepítve).' }
    Write-Host 'Eltávolítva.' -ForegroundColor Green
    return
}

# --- APK kiválasztása ---
if (-not $Apk) {
    $Apk = Get-ChildItem (Join-Path $root 'dist') -Filter 'KarTorrent-*.apk' -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1 -ExpandProperty FullName
}
if (-not $Apk -or -not (Test-Path $Apk)) {
    throw 'Nincs telepíthető APK. Előbb futtasd: tools\proba.ps1 -Mit Apk'
}

# --- Telepítés ---
Write-Host "==> Telepítés a telefonra: $Apk" -ForegroundColor Cyan
& $adb install -r $Apk
if ($LASTEXITCODE -ne 0) { throw 'A telepítés nem sikerült (az adb kimenetét nézd meg).' }
Write-Host 'Telepítve.' -ForegroundColor Green

if ($Inditas) {
    & $adb shell monkey -p $PackageName -c android.intent.category.LAUNCHER 1 | Out-Null
    Write-Host 'Az app elindítva a telefonon.' -ForegroundColor Green
}
