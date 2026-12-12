# Draw Launcher

Isang simpleng Android launcher **na walang app drawer**: lahat ng app ay nasa unang home screen,
may madilim na search bar sa itaas at mga bilog na icon na may pangalan sa ilalim.

## Paano i-install
1. Buksan ang **Releases** ng repo na ito sa phone mo at i-download ang `DrawLauncher.apk`.
2. Buksan ang file. Kung hihingi, payagan ang "Install unknown apps" para sa browser/Files.
3. Pindutin ang **Home** button at piliin ang **Draw Launcher** → **Always / Palagi**.
   (O: Settings → Apps → Default apps → Home app → Draw Launcher.)

## Mga feature
- Lahat ng app sa iisang screen, naka-ayos ayon sa alpabeto; kusang nag-a-update kapag may na-install/na-uninstall.
- Search bar: mag-type para i-filter ang mga app; Enter = buksan ang app (kung isa lang) o maghanap sa web. Mic = voice search.
- **Pindutin nang matagal ang app**: Ilagay sa itaas, Itago, Impormasyon ng app, I-uninstall.
- **Pindutin nang matagal ang bakanteng lugar**: Palitan ang wallpaper, bilang ng column (4/5/6), ipakita ang nakatago, default launcher, settings.
- Mag-swipe pababa sa itaas = notification panel. Mag-swipe pataas sa ibaba = search.
- Ginagamit ang wallpaper ng phone mo.

## Pag-build
`./gradlew assembleRelease` (kailangan ng Android SDK). Kusang nagbu-build ang GitHub Actions sa bawat push.
