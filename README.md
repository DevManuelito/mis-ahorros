# Mis ahorros

App de Android para ahorrar en pesos mexicanos. Funciona sin internet y guarda los datos solo en el teléfono.

**Versión 4.1** · Android 8 o más nuevo · [Descargar el APK](mis-ahorros-v4.1.apk)

## Qué hace

- **Tu plan, a tu manera:** empieza en blanco. Tú creas tus metas y decides cuánto apartar: por día, por semana, por quincena, al mes o sin plan.
- **Calendario:** cuánto metiste, qué toca, qué vence y con cuánta ganancia, con avisos en el teléfono.
- **Dinero:** ingresos, gastos, deudas, presupuesto y fondo de emergencia.
- **CETES:** compra automática, reparto entre metas, reinvertir o retirar, BONDDIA y cuándo puedes usar tu dinero.
- **Simulador y guías:** compara opciones y lee explicaciones cortas de Cetesdirecto, Nu y UDIBONOS.
- **Agentes con IA:** 12 especialistas que proponen; tú decides. También leen fotos.
- **Aprender y practicar:** 14 lecciones y práctica con dinero ficticio.
- **Avisos y seguridad:** recordatorios, huella o PIN, y respaldo en archivo.

No se conecta a bancos ni mueve dinero. No es asesoría financiera certificada.

## Instalar

1. Abre `mis-ahorros-v4.1.apk` en el teléfono y toca **Descargar**.
2. Ábrelo y acepta instalar apps de esta fuente.
3. Si ya tenías una versión anterior, instálala encima. No la desinstales, porque se borran los datos.

## Activar la IA

La IA usa Gemini y necesita internet. Crea una clave en <https://aistudio.google.com/apikey> y pégala en **Ajustes**, dentro de la app. Se guarda solo en el teléfono y no va en el respaldo. No la escribas en este repositorio.

Lo que escribes a los agentes, las fotos que les mandas y los datos que necesitan para contestar se envían a Google.

## Carpetas

| Carpeta | Qué tiene |
|---|---|
| `web/` | Pantallas, cálculos y agentes |
| `src/` | Parte de Android: avisos, huella, cámara y conexión con Gemini |
| `res/` | Icono, colores y textos |
| `pruebas/` | Pruebas de cálculos, Android y pantallas |
| `herramientas/` | Licencias de las letras Inter y Outfit |

## Construir y probar

Se usa Ubuntu con `aapt`, `dalvik-exchange`, `zipalign`, `apksigner`, Java y Node con Playwright. `ANDROID_JAR` apunta al `android-all.jar` de Robolectric (Android 14).

```bash
./probar.sh      # todas las pruebas
./construir.sh   # crea mis-ahorros.apk
```

La carpeta `firma/` no está aquí a propósito. Sin la original, `construir.sh` se detiene. Con `NUEVA_FIRMA=1` crea otra, pero esa app no puede actualizar a la ya instalada.
