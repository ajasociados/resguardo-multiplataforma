#!/bin/zsh
# Resguardo (antes VigenteDOC) para Android.
#   ./android.sh            versión final: deja dist/Resguardo.apk y la instala en el teléfono (por cable o por Wi-Fi)
#   ./android.sh emulador   versión de prueba en el emulador
set -e
here=${0:A:h}
cd "$here/Android"
export JAVA_HOME=~/Library/Android/jdk/Contents/Home ANDROID_HOME=~/Library/Android/sdk
ADB=$ANDROID_HOME/platform-tools/adb
out=$HOME/Library/Developer/VigenteDOC-Android/app/outputs/apk
if [[ "$1" == "play" ]]; then
  ./gradlew -q bundleRelease
  mkdir -p "$here/dist" && cp "$HOME/Library/Developer/VigenteDOC-Android/app/outputs/bundle/release/app-release.aab" "$here/dist/Resguardo-1.8.aab"
  echo "AAB: dist/Resguardo-1.8.aab"
  exit
fi
if [[ "$1" == "emulador" ]]; then
  ./gradlew -q assembleDebug
  $ADB -e install -r $out/debug/app-debug.apk
  $ADB -e shell am start -n rd.ajasociados.vigentedoc/.MainActivity
else
  ./gradlew -q assembleRelease
  mkdir -p "$here/dist" && cp $out/release/app-release.apk "$here/dist/Resguardo.apk"
  echo "APK: dist/Resguardo.apk"
  # Teléfono por cable o, si no, por Wi-Fi (Depuración inalámbrica ya vinculada una vez con "adb pair").
  serial=$($ADB devices | awk 'NR>1 && $2=="device" && $1 !~ /^emulator-/ {print $1; exit}')
  if [[ -z "$serial" ]]; then
    for c in $($ADB mdns services 2>/dev/null | awk '/_adb-tls-connect/{print $3}'); do $ADB connect "$c" >/dev/null 2>&1; done
    sleep 1
    serial=$($ADB devices | awk 'NR>1 && $2=="device" && $1 !~ /^emulator-/ {print $1; exit}')
  fi
  if [[ -n "$serial" ]]; then
    $ADB -s "$serial" install -r $out/release/app-release.apk && echo "Instalada en el teléfono ($serial)."
  else
    echo "No encontré el teléfono. Activa Ajustes › Opciones de desarrollador › Depuración inalámbrica (mismo Wi-Fi que la Mac) o conéctalo por cable."
  fi
fi
