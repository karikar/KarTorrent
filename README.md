# KarTorrent

Android-alkalmazás a **qBittorrent** webes felületének (WebUI API v2) távoli vezérléséhez.
A telefonról kezelheted a szerveren futó qBittorrent-et: torrenteket adhatsz hozzá, szüneteltethetsz,
újraellenőrizhetsz, törölhetsz, a fájlok prioritását állíthatod, és megnézheted a trackereket, a peereket
és a tartalmakat.

## Funkciók

- **Szerverkezelés:** a szerver címe megjegyezhető, a korábban használt szerverek közül választhatsz.
  Belépési adatok (felhasználónév, jelszó) megjegyezhetők, de nem kötelezők: üres felhasználónévvel a program
  belépés nélkül csatlakozik.
- **Átvitel:** letöltési és feltöltési sebesség, összesített adatforgalom, alternatív sebesség be- és kikapcsolása.
- **Torrentlista:** keresés, szűrés állapot szerint (Mind, Letöltés, Feltöltés, Szüneteltetett, Hibás stb.),
  szűrés kategória szerint.
- **Torrent hozzáadása:** magnet-link, URL vagy `.torrent` fájl. A letöltési hely a szerveren már ismert
  mappák közül választható, a kategória és a „szüneteltetve” jelölés is megadható.
- **Részletek négy fülön:** általános adatok, trackerek, peerek, tartalom (fájlonkénti prioritás).
- **Magnet-linkek és `.torrent` fájlok** megnyithatók közvetlenül az alkalmazással.
- **Sötét mód:** a csatlakozási képernyőn és a főképernyő fejlécében kapcsolható; alapértelmezetten a rendszer
  beállítását követi.

## Követelmények

### A qBittorrent szerveren

- qBittorrent 4.x vagy 5.x, a **Webes felület** engedélyezve van
  (Beállítások → Webes felület). Az alkalmazás a `http://` címen éri el a felületet.
- Ha a felületen be van kapcsolva a hitelesítés, az alkalmazásban meg kell adni a felhasználónevet és a jelszót.
- A torrentek indítása/szüneteltetése a WebUI API 2.11 (qBittorrent 5.0) óta `stop`/`start` végpontokat használ,
  régebbi verzióknál automatikusan a `pause`/`resume` végpontok a tartalék.

### Fejlesztéshez és építéshez

- **JDK 21** (a Gradle 8.14 ezzel fut biztosan; az Android Studio beépített JDK 25-ös futtatókörnyezete nem jó).
  A `tools\proba.ps1` a `C:\Program Files\Microsoft\jdk-21*` mappát keresi, ha ott van.
- **Android SDK** (compileSdk 35, minSdk 26). A `local.properties` fájlban add meg az `sdk.dir` útvonalat;
  ez a fájl nincs a verziókezelésben.
- Windows és PowerShell 5.1 (a szkriptek ehhez készültek). A Gradle-burkoló (`gradlew`) a projektben van.

## Felépítés

```
app/
  src/main/java/hu/kartorrent/
    MainActivity.kt        belépési pont, magnet/.torrent intent-kezelés, téma
    data/QbApi.kt          qBittorrent WebUI API v2 kliens (OkHttp)
    data/ServerStore.kt    mentett szerverek és a sötét mód beállítása
    ui/QbViewModel.kt      állapot, lekérdezési ciklus, műveletek
    ui/Screens.kt          Compose-képernyők
  src/test/                JUnit-tesztek (MockWebServer), élő teszt opcionális
  src/androidTest/         Compose UI-tesztek emulátoron
installer/telepito.ps1     APK telepítése USB-n csatlakoztatott telefonra
tools/proba.ps1            tesztek, próba-APK, emulátoros futtatás
```

## Build és tesztek

A `tools\proba.ps1` szkript a fő belépési pont. Módjai:

| Mód | Mit csinál |
| --- | --- |
| `-Mit Teszt` | JUnit-tesztek futtatása. Élő szerver elleni teszthez add meg a `-QbUrl`, `-QbUser`, `-QbPass` paramétert. |
| `-Mit Hibakereses` | A tesztek JVM-hibakereséssel indulnak, a 5005-ös porton várnak csatlakozásra (VS Code-ból csatolható). |
| `-Mit Apk` | Debug APK készítése: `dist\KarTorrent-<verzió>-proba.apk`. |
| `-Mit Kiadas` | Aláírt release APK készítése: `dist\KarTorrent-<verzió>.apk`. Ehhez a release-kulcs kell (lásd lent). |
| `-Mit Telepit` | APK készítése, majd telepítés a telefonra. |
| `-Mit Virtualis` | Az emulátor (AVD, alapértelmezés: `Pixel_8`) indítása, az app és a UI-tesztek futtatása rajta, képernyőkép a `dist\` mappába. |

Példák:

```powershell
.\tools\proba.ps1 -Mit Teszt
.\tools\proba.ps1 -Mit Virtualis -Avd Pixel_8
```

A VS Code `.vscode/launch.json` ugyanezeket a feladatokat indítja (tesztek, hibakeresés, emulátor, telepítés).

## Telepítés telefonra

1. Telefonon kapcsold be a **fejlesztői beállításokat** és a **USB-hibakeresést**, majd csatlakoztasd USB-n.
2. Készíts APK-t, és telepítsd:

   ```powershell
   .\tools\proba.ps1 -Mit Telepit
   ```

   Vagy meglévő APK-val:

   ```powershell
   .\installer\telepito.ps1 -Apk C:\valami\KarTorrent.apk -Inditas
   ```

További kapcsolók: `-Inditas` (telepítés után elindítja), `-Eltavolit` (eltávolítja a `hu.kartorrent` csomagot).

> A korábbi, `hu.qbremote` csomagnevű verzió külön appként települ. Előbb távolítsd el a régit,
> különben a mentett szerverek és beállítások nem kerülnek át.

## Frissítések

A program indításkor ellenőrzi a GitHubon a legutóbbi kiadást. Ha újabb verzió van, párbeszédablakban
felajánlja a letöltést és a telepítést (a kiadási megjegyzésekkel együtt). A csatlakozási képernyőn a
**„Frissítések keresése”** gombbal kézzel is ellenőrizhető.

- A telepítéshez Androidon engedélyezni kell, hogy a KarTorrent telepíthessen alkalmazást; a program ezt
  a beállítási képernyőt megnyitja.
- Az automatikus ellenőrzéshez a GitHub-tárolónak **nyilvánosnak** kell lennie (privát tárolónál a
  frissítés-ellenőrzés csendben nem talál kiadást).

## Kiadás készítése (fejlesztőknek)

1. A release-kulcs a felhasználói profilban van: `%USERPROFILE%\.kartorrent\kartorrent-release.jks`,
   a jelszavak a `%USERPROFILE%\.kartorrent\signing.properties` fájlban. Ezek **nincsenek** a repóban,
   és biztonsági másolatot kell készíteni róluk: kulcs nélkül a meglévő telepítések nem frissíthetők.
2. Növeld a verziót az `app/build.gradle.kts` fájlban (`versionCode` és `versionName`).
3. Készítsd el az APK-t: `.\tools\proba.ps1 -Mit Kiadas`
4. Hozz létre GitHub-kiadást (tag, pl. `v1.2`) és csatold hozzá a `dist\KarTorrent-<verzió>.apk` fájlt.
   A program a tag nevéből (a `v` előtag nélkül) hasonlítja össze a verziót.

Ha a kulcs hiányzik, a `-Mit Kiadas` nem fut le; a debug build (`-Mit Apk`) ettől függetlenül működik.

## Ismert korlátok

- A szerveren nincs fájlböngésző a WebUI API-ban, ezért a letöltési hely csak a szerveren már ismert
  mappák (alapértelmezett mappa, kategóriák mentési helye, meglévő torrentek mappái) közül választható.
- A jelszavak a telefonon sima szövegként, az `SharedPreferences`-ben vannak tárolva. Ha a belépési adatok
  megjegyzése nincs bejelölve, a jelszó nem kerül mentésre.
- HTTPS nincs kényszerítve: a program `http://` címet is elfogad (a qBittorrent alapbeállításával egyezően).

## Licenc

MIT – lásd a [LICENSE](LICENSE) fájlt.
