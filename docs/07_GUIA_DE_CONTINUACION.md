# Guía de continuación

## 1. Poner el entorno en marcha

```bash
git clone <repo> && cd StealthCalcShelter
./tools/build-local.sh debug      # primer APK
./tools/run-tests.sh              # 44 tests
```

Si los binarios del toolchain no existen (sandbox nuevo), hay que recrear `~/jdk/jre17` y
`~/kc2/package`; ambos son artefactos externos y no se versionan. En una máquina normal basta con
Android Studio + JDK 17 y `./gradlew assembleDebug`.

## 2. Mapa rápido de "dónde toco"

| Quiero… | Fichero |
| :--- | :--- |
| Añadir una función matemática | `calculator/TextExpressionEngine.kt` → `parseUnary`/`applyUnaryCall`, y un test en `ExpressionEngineTest` |
| Cambiar el formato de los resultados | `NumFormat` en `TextExpressionEngine.kt` |
| Tocar el teclado o el display | `ui/CalculatorScreen.kt` |
| Cambiar colores/tipografía | `design/DesignSystem.kt`; el modo y el acento se guardan en `ui/theme/ThemePreferences.kt` |
| Añadir un panel nuevo | crear una vista en `ui/`, abrirla desde `CalculatorActivity.showOverlay` |
| Cambiar la política de bloqueo | `core/security/AppLockManager.kt` y `VaultSessionCore.kt` |
| Tocar la cripto de la bóveda | `core/security/VaultCryptoEngine.kt` (**no cambiar formatos sin versión nueva**) |
| Añadir una operación de matrices | `calculator/MatrixMath.kt` y su test |
| Añadir una magnitud de unidades | `calculator/UnitsAndConstants.kt` (`UnitCategory`) |
| Tocar el importador de APK | `virtual/IsolationEngine.kt` |
| Añadir un diagnóstico del perfil | `core/shelter/WorkProfileInspector.kt` |

## 3. Reglas del proyecto

1. **Nada de placeholders.** Si una función no puede implementarse, se documenta como limitación y
   no se expone en la UI.
2. **Nada de dependencias nuevas** sin justificar tamaño y superficie: la app es de cero dependencias.
3. **Todo cambio de formato persistido** (prefs, SQLite, cabecera de bóveda, índice de instancias)
   necesita versión nueva y ruta de migración.
4. **Cada corrección lleva su test** en `app/src/test`; `./tools/run-tests.sh` debe quedar en verde.
5. **No declarar probado** nada que no se haya ejecutado; el apartado de limitaciones se actualiza.

## 4. Próximos pasos sugeridos (por prioridad)

1. **Ejecutar la app en un emulador** (`sdkmanager "system-images;android-35;google_apis;x86_64"`) y
   corregir lo que aparezca. Es el hueco más importante.
2. **Instrumentación**: Espresso para el flujo de la calculadora y de la puerta; UIAutomator para el
   ciclo de la bóveda.
3. **Exportación cifrada de la bóveda** (formato ya definido: zip cifrado con la DEK, nombre opaco) y
   su prueba de ida y vuelta.
4. **Splits de APK**: fusionar `base.apk` + `split_config.*.apk` en una APK única antes de importar.
5. **Migración desde la app anterior**: requiere una muestra del formato antiguo o el código perdido.
6. **R8 real en CI** para medir el APK minificado y generar el mapping.
7. **Internacionalización** (`values-en`, `values-ca`).
8. **Rendimiento**: medir arranque en frío, `dumpsys gfxinfo` del teclado y del grafo.

## 5. Publicar una versión

```bash
# 1. subir versionCode/versionName en app/src/main/AndroidManifest.xml
# 2. compilar y verificar
./tools/build-local.sh release && ./tools/verify_apk.sh build/manual/release/*-signed.apk
# 3. copiar a releases/ y actualizar sumas
cp build/manual/release/StealthCalcShelter-release-signed.apk releases/
(cd releases && sha256sum *.apk > SHA256SUMS.txt)
# 4. CHANGELOG.md y commit
```

Con Gradle, `./gradlew assembleRelease` + `apksigner` con la clave de producción.

## 6. Trampas conocidas

- **`-no-stdlib` no empaqueta la stdlib en el APK.** Solo afecta al classpath de compilación: hay que
  pasar `kotlin-stdlib.jar` a `d8` explícitamente. Si se olvida, la app se cierra al instante sin
  mensaje y **ninguna prueba JVM lo detecta**, porque el runner sí tiene la stdlib en su classpath.
  `build.sh` y `verify_apk.sh` ahora lo comprueban y fallan.
- El `javac` del sandbox es un *shim* sin compilador: no metas fuentes Java en el build manual.
- `aapt2 link` necesita el `res.zip` como argumento posicional, no con `-R`.
- `d8 --output` exige que el directorio exista.
- `kotlinc` 2.5 con R8 9.2 avisa de metadatos Kotlin no soportados: son *warnings*, no errores.
- Los tests que necesitan `Context` **no** se pueden ejecutar en JVM puro aquí (no hay Robolectric);
  se prueban por revisión o se extrae la lógica a una clase sin Android (patrón `VaultSessionCore`).
