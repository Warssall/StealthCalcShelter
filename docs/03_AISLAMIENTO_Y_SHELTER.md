# Aislamiento de aplicaciones y Shelter

## 1. Qué garantiza realmente Android

Una app **no puede** ejecutar otra app dentro de su propio proceso sin root, sin un framework
parcheado o sin reemplazar la máquina virtual de Android. Cualquier «virtualizador» que muestre apps
de terceros funcionando en la misma app lo hace con hooks de `ActivityThread`, `PackageManager` y
`Instrumentation`; eso es frágil, detectable y, en la práctica, evade controles de seguridad.

Este proyecto **no** hace eso. La ejecución aislada se apoya en el mecanismo oficial del sistema:

| Mecanismo | Qué da | Limitación |
| :--- | :--- | :--- |
| **Perfil de trabajo** (managed profile / Shelter) | UID Linux distinto (`≥ 100000`), `/data/user/<id>` separado, apps y datos independientes, cifrado por archivos propio | requiere crear el perfil (Shelter o el equivalente del fabricante) |
| **`CrossProfileApps`** (API 28+) | lanzar la actividad principal de una app instalada en el otro perfil | requiere la misma app firmada en ambos perfiles |
| **Intents públicos de Shelter** | congelar/descongelar apps del perfil de trabajo | requiere Shelter instalado y con perfil propietario activo |

## 2. Contratos de Shelter usados (solo intents, sin código GPL)

| Acción | Extras | Efecto |
| :--- | :--- | :--- |
| `net.typeblog.shelter.action.PUBLIC_FREEZE_ALL` | — | El perfil de trabajo congela todas las apps |
| `net.typeblog.shelter.action.PUBLIC_UNFREEZE_AND_LAUNCH` | `EXTRA_PACKAGE_NAME`, `EXTRA_SHOULD_FREEZE` | Descongela, lanza y re-congela al bloquear la pantalla |

El paquete se valida con una regex de nombre de paquete Android antes de enviar el intent, y los
intents llevan el paquete objetivo de forma explícita.

Shelter es GPL-3.0. Este proyecto **no copia ni enlaza** su código: solo emite `Intent`s con acciones
públicas documentadas, lo que la propia GPL permite sin imponer licencia al emisor. Ver `NOTICE`.

## 3. Qué hace esta app con las APK importadas

1. **Valida** antes de aceptar: tamaño máximo 2 GiB, ZIP legible, `AndroidManifest.xml` presente,
   parser AXML propio (paquete, versión, `minSdk`, `targetSdk`, permisos, ABIs nativas), `minSdk`
   compatible con el dispositivo.
2. **Copia** a `filesDir/virtual_apps/apps/<instanceId>/base.apk`.
3. **Verifica el hash** de la copia contra el calculado antes de copiar (detecta corrupción o
   manipulación durante la importación).
4. **Registra** en `index.db` (TSV) con 17 campos: instancia, paquete, etiqueta, versión, SDKs, ABIs,
   permisos, hash, tamaño, fecha, ruta, congelada, favorita, último lanzamiento, contador.
5. **Lanza** pidiendo al perfil de trabajo (Shelter) o, si no existe, usando el lanzador normal —
   declarándolo en la UI para no fingir aislamiento.

Lo que **no** hace: no instala la APK en el perfil personal (no tiene `REQUEST_INSTALL_PACKAGES` ni
lo necesita), no intercepta su ejecución y no afirma que la app esté aislada si no lo está.

## 4. Diagnóstico mostrado al usuario

`WorkProfileInspector` lee y muestra:

- `UserManager.isManagedProfile()`
- UID Linux y usuario derivado (`uid / 100000`)
- ruta de datos privada (`context.dataDir`)
- estado FBE (`StorageManager.isFileEncryptedNativeOrEmulated`)
- visibilidad de los endpoints de Shelter (`queryIntentActivities`)
- nº de perfiles contraparte (`CrossProfileApps.targetUserProfiles`)
- permisos sensibles solicitados por esta app

Si el dispositivo no ofrece perfil de trabajo, la pantalla lo dice explícitamente en lugar de mostrar
un estado falso de aislamiento.

## 5. Configurar Shelter (guía)

1. Instala **Shelter** desde F-Droid (u obtén un perfil de trabajo del fabricante).
2. Concede a Shelter el perfil de trabajo y activa el «profile owner».
3. Instala esta app **en el perfil de trabajo** (Shelter → «Instalar en Shelter» o `adb` con
   `--user <id>`).
4. En la bóveda → pestaña **Shelter**, pulsa «Congelar todas las apps de Shelter».
5. Para lanzar una app importada, usa «Lanzar» en el detalle de la instancia.

## 6. Limitaciones conocidas

- Sin Shelter/OEM, no hay aislamiento real: la app lo indica y limita la función a la gestión y
  validación de APKs.
- `PUBLIC_UNFREEZE_AND_LAUNCH` no permite pasar parámetros arbitrarios a la app lanzada.
- Algunos fabricantes bloquean intents entre perfiles; en ese caso el lanzamiento falla y se informa.
- Las apps con `minSdk` superior al dispositivo se rechazan en la importación.
- Los splits/APK bundles no se combinan en esta versión: se importa la APK base (los splits
  adicionales no se fusionan). Es una limitación real y está anotada en el CHANGELOG.
