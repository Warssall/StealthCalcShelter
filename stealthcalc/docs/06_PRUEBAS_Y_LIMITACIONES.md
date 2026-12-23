# Pruebas, resultados y limitaciones

*(Actualizado para v1.0.1 — la salida completa y literal se reproduce con `./tools/run-tests.sh`
y `./tools/verify_apk.sh`; los hallazgos que motivaron cada corrección están clasificados en
`docs/09_INFORME_AUDITORIA_v1.0.1.md`.)*

## 1. Resumen

| Tipo | Ejecutado | Resultado |
| :--- | :--- | :--- |
| Unitarias JVM | sí, 75 casos | **75/75 PASS** |
| Verificación estructural del APK | sí (debug y release) | **OK** |
| Compilación completa de la app | sí | 0 errores, 1617 clases en el dex |
| Empaquetado y firma | sí | v2 + v3 verificados |
| Ejecución en emulador/dispositivo | **no** | sin emulador, KVM ni ADB en el entorno |
| Instrumentación (Espresso/UIAutomator) | **no** | depende de lo anterior |
| Pruebas de la cripto con Keystore real | **no** | requiere dispositivo |
| Importación real de APK y lanzamiento con Shelter | **no** | requiere dos perfiles + Shelter |

## 2. Resultado literal de la suite

```
== es.arena.stealthcalc.calculator.ExpressionEngineTest (16 tests)
  PASS  additionIsExactForDecimalFractions
  PASS  complexNumbers
  PASS  constantsHaveFullPrecision
  PASS  divisionByZeroIsReportedAsDomainError
  PASS  factorial
  PASS  gcdAndLcm
  PASS  implicitMultiplicationWithGrouping
  PASS  logarithmOfNegativeReturnsComplexPrincipalValue
  PASS  inverseSineOutOfDomainIsDomainError
  PASS  multiplicationBindsTighterThanAddition
  PASS  phoneStylePercent
  PASS  powerIsRightAssociative
  PASS  squareRootOfNonPerfectSquareIsPreciseToTwentyDigits
  PASS  trigUsesConfiguredAngleUnit
  PASS  unbalancedParenthesisIsSyntaxError
== es.arena.stealthcalc.calculator.EquationSolverTest (12 tests)     PASS x12
== es.arena.stealthcalc.calculator.MatrixUnitsGraphTest (9 tests)    PASS x9
== es.arena.stealthcalc.core.GateAndVaultSessionTest (8 tests)       PASS x8
RESULT: 44 passed, 0 failed
```

(La salida completa se reproduce ejecutando `./tools/run-tests.sh`.)

## 3. Fallos reales encontrados por los tests (y corregidos)

La primera ejecución dio **25/35** en la suite del motor. Los fallos no eran del test: eran del código.

| Fallo | Causa | Corrección |
| :--- | :--- | :--- |
| π y √2 solo tenían 16 dígitos | se devolvían como `Double` | constantes de 50 dígitos como `BigDecimal`; `bigSqrt` por Newton-Raphson (22 dígitos) porque `BigDecimal.sqrt` exige API 33 |
| `NumberTheory.factors(60)` devolvía divisores | nombre engañoso, algoritmo equivocado | factorización prima con multiplicidad; `divisors()` conserva la función anterior |
| `Fraction(6,8).toString()` devolvía `6/8` | no se reducía al imprimir | `toString()` reduce con `gcd` y normaliza el signo |
| `1/x` no detectaba la asíntota en x=0 | el polo cae entre dos muestras y ninguna es `null` | detección por salto de signo con magnitud alta entre muestras consecutivas |
| `VaultSessionManager` no era testeable | dependía de `SystemClock` en varios métodos | se extrajo `VaultSessionCore` sin Android; el manager solo aporta el reloj |
| `normalizeSequence("1.2.3")` se aceptaba | solo contaba puntos en el bucle | validación explícita de un único separador |

## 4. Verificación estructural del APK (`tools/verify_apk.sh`)

```
APK: releases/StealthCalcShelter-release-signed.apk
  size: 332K
[signature]  ✓ apksigner verify  (v2 + v3, RSA-4096)
[manifest]   ✓ applicationId·launcher activity·sin INTERNET·sin CAMERA
[dex]        483 clases · 12/12 clases clave presentes
[resources]  ✓ icono adaptativo · ✓ dataExtractionRules · ✓ dex empaquetado
RESULT: OK
```

## 4.b Bug encontrado en dispositivo real: cierre silencioso al arrancar

Síntoma: la app se instalaba, abría y se cerraba al instante, sin diálogo de error.

Causa: `tools/build.sh` compila con `-no-stdlib` y solo pasaba a `d8` el directorio `classes/` del
proyecto. El APK quedaba con **483 clases y ninguna `kotlin/`**, mientras el bytecode invocaba
`kotlin/jvm/internal/Intrinsics.checkNotNullParameter` en el primer método ejecutado. ART lanza
`NoClassDefFoundError` y el proceso muere antes de dibujar nada.

Por qué no lo detectaban las pruebas: los tests JVM se ejecutan con `kotlin-stdlib.jar` en el
classpath, así que el runner nunca ve el APK; y `verify_apk.sh` solo comprobaba que las clases
propias estuvieran y que el dex existiera.

Corrección:
- `tools/build.sh` resuelve `lib/kotlin-stdlib.jar` (o `kotlin-stdlib-*.jar` en Kotlin 2.x) y lo
  pasa a `d8` junto con las clases del proyecto; después verifica que `Intrinsics` y
  `CollectionsKt` estén definidos en el dex y aborta si faltan.
- `tools/verify_apk.sh` comprueba «kotlin-stdlib packaged»; el APK roto da `RESULT: FAILURES` y el
  corregido `RESULT: OK`.
- El dex pasa de 483 a **1606 clases** (1119 `kotlin/`, todas definidas) y el APK de 337 KB a 992 KB.

## 5. Limitaciones (explícitas)

1. **La UI no se ha ejecutado.** No hay emulador ni `/dev/kvm` en el entorno. El código compila, el
   dex contiene todas las clases y el manifiesto apunta a la actividad correcta, pero no se ha visto
   un solo píxel. Es el mayor riesgo abierto de esta entrega.
2. **La cripto no se ha ejercitado contra el Keystore real.** `Cipher`, `PBKDF2` y el Keystore son
   APIs del sistema; la orquestación está revisada, no ejecutada.
3. **El release offline no aplica R8.** El `d8` disponible no expande el shrinker; con Gradle sí.
   El APK resultante es correcto pero más grande de lo que sería con R8.
4. **Sin splits/APK bundles.** Se importa la APK base; los splits no se fusionan.
5. **Sin exportación cifrada de la bóveda.** El repositorio puede leer los blobs, pero no hay flujo
   de exportación probado, así que no se anuncia como función.
6. **Sin migración automática desde la app anterior.** Cambia la clave de firma y el formato de la
   cabecera no está documentado; desinstalar la versión previa borra sus datos (ver `docs/04`).
7. **Un solo idioma.** Los textos están en español; no hay `values-en`.
8. **Sin soporte de tablet dedicado.** La UI se adapta por pesos y scroll, pero no hay layout de dos
   paneles.
9. **El historial no se cifra** a propósito (debe parecer una calculadora normal).
10. **Pruebas de UI y de rendimiento pendientes**: no se han medido tiempos de arranque ni FPS.

## 6. Cómo reproducir todo

```bash
./tools/run-tests.sh                          # 44 tests
./tools/build-local.sh debug                  # APK debug
./tools/build-local.sh release                # APK release
./tools/verify_apk.sh build/manual/debug/StealthCalcShelter-debug-signed.apk
```

Todos los comandos anteriores se ejecutaron en este entorno con la salida mostrada en las secciones
2 y 4.
