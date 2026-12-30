#!/bin/bash
# Construye el APK con las herramientas de Ubuntu: aapt, dalvik-exchange, zipalign y apksigner.
set -euo pipefail
cd "$(dirname "$0")"
rm -rf assets; mkdir assets; cp web/{estilo.css,calculos.js,app.js,inter.woff2,outfit.woff2} assets/; cp web/plataforma-android.js assets/plataforma.js
CSP="<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; font-src 'self'; img-src data:\">"
sed "s#<!--CSP-->#$CSP#" web/index.html > assets/index.html
rm -rf pagina; mkdir pagina; cp web/{index.html,estilo.css,calculos.js,app.js,inter.woff2,outfit.woff2} pagina/; cp web/plataforma-web.js pagina/plataforma.js # la misma app para publicar en Claude
FW=${ANDROID_JAR:-/opt/abt/android-all.jar}; O=salida; rm -rf $O; mkdir -p $O/{gen,clases}
aapt package -f -m -J $O/gen -M AndroidManifest.xml -S res -A assets -I "$FW" -F $O/base.apk
javac -nowarn -Xlint:-options --release 8 -encoding UTF-8 -cp "$FW" -d $O/clases $(find src $O/gen -name '*.java')
dalvik-exchange --dex --min-sdk-version=26 --output=$O/classes.dex $O/clases
(cd $O && aapt add base.apk classes.dex >/dev/null)
zipalign -f 4 $O/base.apk $O/alineado.apk
# Sin la misma firma Android no acepta actualizaciones, y desinstalar borra los ahorros. No compartas la carpeta firma.
if [ ! -f firma/firma.jks ]; then
  [ "${NUEVA_FIRMA:-}" = 1 ] || { echo "Falta firma/firma.jks. Recupérala, o usa NUEVA_FIRMA=1 para una app que no actualizará a la anterior."; exit 1; }
  mkdir -p firma; head -c 24 /dev/urandom | base64 | tr -dc A-Za-z0-9 > firma/clave.txt
  keytool -genkeypair -keystore firma/firma.jks -storepass:file firma/clave.txt -keypass:file firma/clave.txt -alias app -keyalg RSA -keysize 2048 -validity 12000 -dname "CN=Mis ahorros" 2>/dev/null
fi
apksigner sign --ks firma/firma.jks --ks-pass file:firma/clave.txt --out mis-ahorros.apk $O/alineado.apk
apksigner verify --min-sdk-version 26 mis-ahorros.apk && ls -l mis-ahorros.apk
