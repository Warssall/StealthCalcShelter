# Arquitectura

## 1. Vista general

Aplicación Android de **actividad única**. El usuario nunca abandona `CalculatorActivity`: la
calculadora es la vista raíz y todo lo demás (historial, herramientas, bóveda, ajustes, pantalla de
bloqueo) son vistas que se apilan en un `FrameLayout`. Esto reduce componentes expuestos en el
manifiesto a exactamente uno y elimina el paso de estado sensible por `Intent`/`Bundle`.

```
                    ┌──────────────────────────────┐
                    │      CalculatorActivity      │
                    │  (único componente exportado)│
                    └──────────────┬───────────────┘
                                   │ FrameLayout root
        ┌──────────────────────────┼───────────────────────────────┐
        │                          │                               │
  CalculatorScreen            Overlays (vistas)              LockScreen
  (calculadora + pads)   HistoryPanel / ToolsSheet          (PIN + biometría)
                         SettingsScreen / GateScreen
                               VaultScreen
                                   │
                    ┌──────────────┼──────────────────┐
                    │              │                  │
             calculadora       seguridad           virtual
        (motor + solver)   (gate, cripto,     (parser AXML,
                            sesión, PIN)       validador, store)
                    │              │                  │
                    └───────► core/engine (AOSP exacto) ◄──────────┘
```

## 2. Paquetes

| Paquete | Responsabilidad | Depende de |
| :--- | :--- | :--- |
| `core.engine` | Aritmética exacta reconstruida del AOSP `ExactCalculator`: `CR`, `BoundedRational`, `UnifiedReal`, `Evaluator`, `ExpressionDB`, `CalculatorExpr`, teclados (`KeyMaps`), recursos (`EngineResources`) | solo JDK |
| `calculator` | Fachada moderna: `TextExpressionEngine` (parser textual), `EquationSolver`, `UnitConverter`, `Matrix`, `GraphMath`, `HistoryRepository`, `CalculatorSettings`, `CalculatorPresenter` | `core.engine` |
| `core.security` | `DiscreetAccessGate` (puerta), `VaultCryptoEngine` (cripto), `VaultSessionCore`/`VaultSessionManager` (sesión), `AppLockManager` (PIN/biometría) | `core.vault` indirectamente |
| `core.vault` | `EncryptedVaultRepository`: notas, archivos y objetivos de Shelter cifrados | `core.security` |
| `core.shelter` | `ShelterIntegrationController` (intents públicos), `WorkProfileInspector` (diagnóstico) | framework |
| `virtual` | `ApkManifestParser` (AXML), `ApkValidator` (SHA-256 + checks), `VirtualAppStore` (instancias) | framework |
| `design` | `AppColors` (8 acentos × claro/oscuro/AMOLED), tipografía, espaciado, radios, movimiento, háptica, superficies | framework |
| `ui` | Actividad, pantallas y widgets dibujados a mano | todo lo anterior |

Regla de dependencias: `ui → calculator/core → core.engine`. Ningún paquete de lógica importa
`android.*` salvo donde es imprescindible (cripto del Keystore, SQLite, `Context` de prefs), y esas
piezas están aisladas para poder probarse en JVM (`VaultSessionCore` es el ejemplo: cero imports de
Android).

## 3. Flujo de cálculo

```
tecla → CalculatorPresenter.insert(texto)
             │  debounce 130 ms
             ├──► TextExpressionEngine.evaluate()  (vista previa "= …")
             │
       '=' ──┴──► CalculatorPresenter.commit()
                    │
                    ├── ¿la expresión es la secuencia secreta? ──► DiscreetAccessGate
                    │        (si sí: NO se guarda en historial, se abre la bóveda)
                    │
                    ├── HistoryRepository.add()  (SQLite + espejo formato antiguo)
                    └── Listener.onCommitted(EvalOutcome)  → pintar resultado
```

`EvalOutcome` contiene `primary` (texto principal), `secondary` (forma alternativa exacta/aproximada),
`exact` y `numericValue`. El presenter formatea con `NumFormat` y decide si mostrar fracción exacta.

## 4. Flujo de la puerta discreta

```
evaluateEqualsTrigger(texto)
  ├─ normalizeSequence(texto) → null si contiene operadores/letras → Ignore
  ├─ bóveda no provisionada y secuencia == "0.0000" → OpenFirstTimeSetup
  ├─ bóveda provisionada y secuencia == la del usuario → UnlockedVault
  └─ en otro caso → Ignore + recordFailedAttempt() (backoff exponencial silencioso)
```

Un `Ignore` es indistinguible de un cálculo normal para el usuario: el resultado se muestra y se
guarda igual. Nunca hay mensajes de error específicos que revelen la puerta.

## 5. Flujo de la bóveda

```
UnlockedVault
   ├─ VaultCryptoEngine.unlockVaultEnvelope(passcode) → DEK
   ├─ VaultSessionManager.startSession(DEK)   (se borra el array de entrada)
   └─ VaultScreen
        ├─ cada operación: acquireDekOrNull() → repositorio → wipeBytes(copia)
        ├─ onStop / 120 s sin interacción → lockAndWipe()
        └─ FLAG_SECURE activo mientras la pantalla está montada
```

## 6. Flujo de instancias virtuales

```
SAF picker → Uri
   └─ VaultScreen.importApkFromUri
        ├─ copia a cacheDir
        ├─ ApkValidator.validate()   (tamaño, zip, AndroidManifest.xml, AXML, SHA-256, ABI)
        ├─ VirtualAppStore.import()  (apps/<id>/base.apk, hash verificado tras copiar)
        └─ índice TSV index.db actualizado de forma atómica
   lanzar → ShelterIntegrationController.launchIsolatedWorkApp(pkg)
        ├─ intent público de Shelter (deshielo + launch + recongelado)
        └─ si no hay Shelter: intent de lanzador normal (declarado en la UI)
```

## 7. Decisiones y alternativas descartadas

| Decisión | Alternativas evaluadas | Motivo |
| :--- | :--- | :--- |
| UI con framework + Canvas | Jetpack Compose, XML + AppCompat | Compose y AndroidX no son construibles sin Maven/Google Maven en el entorno; además +2 MB y superficie de ataque. Se optó por un sistema de diseño propio con el mismo resultado visual |
| Actividad única | Múltiples Activities/Fragments | Menos superficie exportada, sin serialización de estado sensible |
| `TextExpressionEngine` sobre el motor AOSP | Portar solo el evaluador de teclas AOSP | El evaluador AOSP trabaja con edición incremental de teclas; el parser textual permite pegar, compartir y reutilizar expresiones, y se reutiliza en solver, unidades y gráficas |
| Delegar el aislamiento en el perfil de trabajo | Motor de virtualización propio (hooks de `ActivityThread`) | Requiere root/parcheo, frágil por versión, y la instrucción del proyecto prohíbe evadir controles de seguridad |
| SQLite para historial | JSON/prefs | El formato original ya era SQLite; se conserva la compatibilidad |
| `VaultSessionCore` sin Android | Probar el singleton con Robolectric | Robolectric no está disponible offline; separar el núcleo da tests JVM reales y rápidos |

## 8. Métricas del código

| Métrica | Valor |
| :--- | :--- |
| Ficheros Kotlin de producción | 47 |
| Líneas de producción | ~24 600 |
| Líneas de test | ~443 |
| Clases en el dex | 483 |
| Tamaño del APK | 308 KB |
| Dependencias de runtime | kotlin-stdlib | 
