<#
.SYNOPSIS
    Teszt-bot és próba-APK a jelenlegi kódból – kiadás, commit és feltöltés NÉLKÜL.

.DESCRIPTION
    -Mit Teszt       : JUnit-tesztek futtatása egy hamis qBittorrent-szerver ellen.
                       Ha -QbUrl meg van adva, az élő teszt is lefut a megadott szerveren.
    -Mit Hibakereses : a tesztek JVM-hibakereséssel indulnak, a 5005-ös porton várnak a csatlakozásra
                       (VS Code: "Teszt hibakeresés" összetett indítás).
    -Mit Apk         : debug APK készítése: dist\KarTorrent-<verzió>-proba.apk
    -Mit Telepit     : APK készítése, majd telepítés az USB-n csatlakoztatott telefonra (installer\telepito.ps1)
    -Mit Virtualis   : az Android-emulátor (AVD) elindítása, az app és a UI-tesztek futtatása rajta,
                       majd képernyőkép a dist\ mappába. A már futó emulátort újrahasználja.
    -Mit Kiadas      : aláírt release APK: dist\KarTorrent-<verzió>.apk (release-kulcs kell, lásd README)
    -Mit Mind        : tesztek + APK

.EXAMPLE
    .\tools\proba.ps1
    .\tools\proba.ps1 -Mit Teszt -QbUrl http://192.168.1.10:8080 -QbUser admin -QbPass titok
    .\tools\proba.ps1 -Mit Telepit
    .\tools\proba.ps1 -Mit Virtualis -Avd Medium_Phone_API_37.0
#>
param(
    [ValidateSet('Teszt', 'Hibakereses', 'Apk', 'Kiadas', 'Telepit', 'Virtualis', 'Mind')] [string]$Mit = 'Teszt',
    [string]$QbUrl,
    [string]$QbUser,
    [string]$QbPass,
    [string]$Avd = 'Pixel_8'
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$gradlew = Join-Path $root 'gradlew.bat'
$dist = Join-Path $root 'dist'

$Version = ([regex]::Match([IO.File]::ReadAllText((Join-Path $root 'app\build.gradle.kts')), 'versionName\s*=\s*"([^"]+)"')).Groups[1].Value
if (-not $Version) { $Version = '1.0' }

# A Gradle 8.14 a JDK 21-gyel fut biztosan; ha nincs ilyen telepítve, a meglévő JAVA_HOME marad.
$jdk = Get-ChildItem 'C:\Program Files\Microsoft' -Filter 'jdk-21*' -Directory -ErrorAction SilentlyContinue | Select-Object -First 1
if ($jdk) { $env:JAVA_HOME = $jdk.FullName }
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }

function Invoke-Gradle {
    param([string[]]$GradleArgs)
    # A Gradle a stderr-re is ír (figyelmeztetések); ilyenkor a 'Stop' beállítás nem szabad, hogy megszakítsa a futást.
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $gradlew --no-daemon @GradleArgs 2>&1 | ForEach-Object { "$_" } | Out-Host
    }
    finally {
        $ErrorActionPreference = $prev
    }
    if ($LASTEXITCODE -ne 0) { throw "A Gradle sikertelen: gradlew $($GradleArgs -join ' ')" }
}

function Set-QbEnv {
    if ($QbUrl) {
        $env:QB_URL = $QbUrl
        $env:QB_USER = $QbUser
        $env:QB_PASS = $QbPass
    }
}

function Clear-QbEnv {
    Remove-Item Env:QB_URL, Env:QB_USER, Env:QB_PASS -ErrorAction SilentlyContinue
}

function Invoke-Tesztek {
    Set-QbEnv
    try { Invoke-Gradle @('testDebugUnitTest') }
    finally { Clear-QbEnv }
    $report = Join-Path $root 'app\build\reports\tests\testDebugUnitTest\index.html'
    Write-Host "`nTeszt-jelentés: $report" -ForegroundColor Green
}

function Invoke-Hibakereses {
    Write-Host 'A tesztek a 5005-ös porton várnak a hibakeresőre. VS Code-ban indítsd a "Teszt hibakeresés" összetett konfigurációt.' -ForegroundColor Yellow
    Set-QbEnv
    try { Invoke-Gradle @('testDebugUnitTest', '--debug-jvm') }
    finally { Clear-QbEnv }
}

function New-KiadasApk {
    if (-not (Test-Path (Join-Path $env:USERPROFILE '.kartorrent\signing.properties'))) {
        throw 'Hiányzik a release-aláírás: %USERPROFILE%\.kartorrent\signing.properties (lásd README).'
    }
    Invoke-Gradle @('assembleRelease')
    $src = Join-Path $root 'app\build\outputs\apk\release\app-release.apk'
    if (-not (Test-Path $src)) { throw 'Nem található a készült release APK.' }
    New-Item -ItemType Directory -Force $dist | Out-Null
    $apk = Join-Path $dist "KarTorrent-$Version.apk"
    Copy-Item $src $apk -Force
    Write-Host ("`nKiadás-APK: {0} ({1:N1} MB)" -f $apk, ((Get-Item $apk).Length / 1MB)) -ForegroundColor Green
    return $apk
}

function New-ProbaApk {
    Invoke-Gradle @('assembleDebug')
    $src = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
    if (-not (Test-Path $src)) { throw 'Nem található a készült APK.' }
    New-Item -ItemType Directory -Force $dist | Out-Null
    $apk = Join-Path $dist "KarTorrent-$Version-proba.apk"
    Copy-Item $src $apk -Force
    Write-Host ("`nPróba-APK: {0} ({1:N1} MB)" -f $apk, ((Get-Item $apk).Length / 1MB)) -ForegroundColor Green
    return $apk
}

$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$emulatorExe = Join-Path $env:ANDROID_HOME 'emulator\emulator.exe'
$appPackage = 'hu.kartorrent'
$testPackage = 'hu.kartorrent.test'

function Invoke-Adb {
    # Az adb a stderr-re is ír (pl. "daemon started"), ezért itt nem állunk meg hibára; a kimenetet adja vissza.
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try { return (& $adb @args 2>&1 | ForEach-Object { "$_" }) }
    finally { $ErrorActionPreference = $prev }
}

function Get-EmulatorSerial {
    # A futó emulátor sorszáma (pl. emulator-5554), ha van ilyen
    Invoke-Adb devices | ForEach-Object { if ($_ -match '^(emulator-\d+)\s+device\s*$') { $Matches[1] } } | Select-Object -First 1
}

function Start-VirtualDevice {
    $serial = Get-EmulatorSerial
    if ($serial) {
        Write-Host "Már fut egy emulátor ($serial), azt használom." -ForegroundColor Yellow
        return $serial
    }
    if (-not (Test-Path $emulatorExe)) { throw 'Nem található az emulator (Android SDK emulator mappa).' }
    $avds = @(& $emulatorExe -list-avds)
    if ($avds -notcontains $Avd) { throw "Nincs ilyen virtuális gép: $Avd. Elérhető: $($avds -join ', ')" }

    Write-Host "==> Virtuális gép indítása: $Avd" -ForegroundColor Cyan
    # Külön ablakban indul, hogy a szkript ne várjon rá; a snapshot nélküli indítás tiszta állapotot ad.
    Start-Process -FilePath $emulatorExe -ArgumentList @('-avd', $Avd, '-no-snapshot-save', '-no-boot-anim') | Out-Null

    $deadline = (Get-Date).AddMinutes(6)
    $bootDone = $false
    while (-not $bootDone -and (Get-Date) -lt $deadline) {
        Start-Sleep -Seconds 3
        $serial = Get-EmulatorSerial
        if ($serial) {
            $boot = (Invoke-Adb -s $serial shell getprop sys.boot_completed) -join ''
            $bootDone = ($boot.Trim() -eq '1')
        }
    }
    if (-not $bootDone) { throw 'Az emulátor nem állt készen 6 perc alatt (lásd az emulátor ablakát).' }
    Write-Host "Az emulátor kész: $serial" -ForegroundColor Green
    return $serial
}

function Set-ScreenReady {
    # Ébren tartott, feloldott képernyő és kikapcsolt animációk: különben az Activity háttérbe kerül,
    # és a Compose-tesztek nem találják a felületet.
    param([string]$Serial)
    Invoke-Adb -s $Serial shell svc power stayon true | Out-Null
    Invoke-Adb -s $Serial shell input keyevent KEYCODE_WAKEUP | Out-Null
    Invoke-Adb -s $Serial shell wm dismiss-keyguard | Out-Null
    Invoke-Adb -s $Serial shell input keyevent KEYCODE_MENU | Out-Null
    foreach ($scale in 'window_animation_scale', 'transition_animation_scale', 'animator_duration_scale') {
        Invoke-Adb -s $Serial shell settings put global $scale 0 | Out-Null
    }
}

function Invoke-Virtualis {
    $serial = Start-VirtualDevice

    Write-Host "`n==> Az app és a UI-tesztek build-elése" -ForegroundColor Cyan
    Invoke-Gradle @('assembleDebug', 'assembleDebugAndroidTest')
    $appApk = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
    $testApk = Join-Path $root 'app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk'

    Write-Host "==> Telepítés az emulátorra ($serial)" -ForegroundColor Cyan
    $inst = Invoke-Adb -s $serial install -r $appApk
    $inst | Out-Host
    if (-not ($inst -match '^Success')) { throw 'Az app telepítése az emulátorra nem sikerült.' }
    $instTest = Invoke-Adb -s $serial install -r -t $testApk
    $instTest | Out-Host
    if (-not ($instTest -match '^Success')) { throw 'A teszt-APK telepítése nem sikerült.' }
    # Tiszta állapot: ne maradjon régi kapcsolati beállítás az appban
    Invoke-Adb -s $serial shell pm clear $appPackage | Out-Null
    Set-ScreenReady $serial

    Write-Host "==> UI-tesztek futtatása az emulátoron" -ForegroundColor Cyan
    $output = (Invoke-Adb -s $serial shell am instrument -w -r "$testPackage/androidx.test.runner.AndroidJUnitRunner") -join "`n"
    $output | Out-Host
    if ($output -notmatch 'OK \(\d+ tests?\)') { throw 'Az emulátoros UI-tesztek sikertelenek (lásd fent).' }
    Write-Host "UI-tesztek: $([regex]::Match($output, 'OK \(\d+ tests?\)').Value)" -ForegroundColor Green

    # Képernyőkép az app kezdőképernyőjéről (friss indítás, hogy a teszt billentyűzete ne maradjon nyitva)
    Invoke-Adb -s $serial shell pm clear $appPackage | Out-Null
    Invoke-Adb -s $serial shell monkey -p $appPackage -c android.intent.category.LAUNCHER 1 | Out-Null
    Start-Sleep -Seconds 3
    Invoke-Adb -s $serial shell screencap -p /sdcard/kartorrent-kepernyo.png | Out-Null
    New-Item -ItemType Directory -Force $dist | Out-Null
    $shot = Join-Path $dist 'emulator-kepernyo.png'
    Invoke-Adb -s $serial pull /sdcard/kartorrent-kepernyo.png $shot | Out-Null
    Invoke-Adb -s $serial shell rm /sdcard/kartorrent-kepernyo.png | Out-Null
    Write-Host "Képernyőkép: $shot" -ForegroundColor Green
}

switch ($Mit) {
    'Virtualis' { Invoke-Virtualis }
    'Teszt' { Invoke-Tesztek }
    'Hibakereses' { Invoke-Hibakereses }
    'Apk' { New-ProbaApk | Out-Null }
    'Kiadas' { New-KiadasApk | Out-Null }
    'Telepit' {
        $apk = New-ProbaApk
        & (Join-Path $PSScriptRoot 'telepito.ps1') -Apk $apk -Inditas
    }
    'Mind' {
        Invoke-Tesztek
        New-ProbaApk | Out-Null
    }
}
