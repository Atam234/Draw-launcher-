# Draw Launcher

Isang simpleng Android launcher **na walang app drawer**: lahat ng app ay nasa unang home screen,
may madilim na search bar sa itaas at mga bilog na icon na may pangalan sa ilalim.

## Paano i-install
1. Buksan ang **Releases** ng repo na ito sa phone mo at i-download ang `DrawLauncher.apk`.
2. Buksan ang file. Kung hihingi, payagan ang "Install unknown apps" para sa browser/Files.
3. Pindutin ang **Home** button at piliin ang **Draw Launcher** → **Always / Palagi**.
   (O: Settings → Apps → Default apps → Home app → Draw Launcher.)

## Mga feature
- **Tunay na home screen, walang drawer**: lahat ng app ay nakalagay mismo sa mga pahina ng home screen. Mag-swipe pakaliwa/pakanan para lumipat ng pahina.
- **Ilipat ang app**: pindutin nang matagal at i-drag kahit saan. Dalhin sa gilid ng screen para lumipat ng pahina.
- **Gumawa ng folder**: i-drag ang isang app at ipatong sa ibang app. I-tap ang pangalan ng folder para palitan ito.
- Ang bagong install na app ay kusang napupunta sa dulo ng home screen.
- **Pindutin nang matagal (nang hindi ginagalaw)** ang app: Impormasyon ng app, Alisin sa home (itago), I-uninstall.
- **Pindutin nang matagal ang bakanteng lugar**: wallpaper, bilang ng column, ayusin ayon sa alpabeto, ibalik ang nakatago, default launcher, settings.
- Search bar sa itaas: hanapin ang app o sa web; mic para sa voice search.
- Swipe pababa = notifications. Swipe pataas = search.

## Pag-build
`./gradlew assembleRelease` (kailangan ng Android SDK). Kusang nagbu-build ang GitHub Actions sa bawat push.
