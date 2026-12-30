#!/bin/bash
# Cálculos, avisos de Android y las dos interfaces, en paralelo.
cd "$(dirname "$0")"; FW=${ANDROID_JAR:-/opt/abt/android-all.jar}; T=$(mktemp -d); export FOTOS=${FOTOS:-$T/}
(javac -nowarn -d $T -cp "$FW" src/mx/misahorros/app/{Calculo,Gemini}.java pruebas/Pruebas.java && java -cp "$T:$FW" mx.misahorros.app.Pruebas) 2>&1 | grep -vE 'JAVA_|^Note' &
node pruebas/calculos.js & node pruebas/interfaz.js & node pruebas/pagina.js & wait
