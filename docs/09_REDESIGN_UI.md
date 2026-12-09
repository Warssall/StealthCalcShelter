# Rediseño UI/UX — Allwars Tries Chat (v1.1.0)

Documento del rediseño integral de la interfaz de la aplicación (antes «Refugio»),
con nombre visible **Allwars Tries Chat**. El alcance es **exclusivamente la capa de
presentación**: identidad de marca, recursos gráficos, layouts y animaciones. La
arquitectura, los protocolos criptográficos, el cifrado local, la biometría, Tor,
los proxies, los servidores y la gestión de claves quedan intactos (ver
[§7 Verificación](#7-verificación-de-seguridad-y-compatibilidad)).

---

## 1. Identidad

| Elemento | Valor |
|---|---|
| Nombre visible (`app_name`, splash, bloqueo, notificaciones, biometría) | **Allwars Tries Chat** |
| Identificador interno (INTOCABLE, sin cambios) | `org.refugio.messenger` |
| Esquema de invitación (INTOCABLE, sin cambios) | `refugio://invite` |
| IDs de canal de notificación (INTOCABLE) | `msg`, `conn` (el texto visible «Mensajes»/«Conexión» se conserva) |
| Log tags (INTOCABLE) | `RefugioNet`, `RefugioVault`, … |

El renombrado es selectivo: solo texto visible. Nombres de paquete, bases de datos,
claves KV, rutas y etiquetas de log no se tocan para preservar la compatibilidad con
instalaciones previas.

## 2. Paleta centralizada (`res/values/colors.xml`)

Colores oficiales (los valores exactos usados en código y layouts):

| Token | HEX | Uso |
|---|---|---|
| `atc_amoled_black` | `#000000` | Fondo AMOLED puro |
| `atc_bg` | `#09070F` | Fondo de pantalla |
| `atc_surface` | `#14101E` | Superficie (barras, inputs) |
| `atc_card` | `#1D152B` | Tarjetas y burbujas recibidas |
| `atc_stroke` | `#30243F` | Bordes y separadores |
| `atc_primary` | `#7C3AED` | Acción principal (botón enviar, badges) |
| `atc_secondary` | `#9333EA` | Degradados |
| `atc_accent` | `#A855F7` | Acentos, iconos, indicadores |
| `atc_highlight` | `#C4B5FD` | Texto destacado/meta |
| `atc_text` | `#F5F3FF` | Texto principal |
| `atc_text2` | `#A39AB5` | Texto secundario |
| `atc_white` | `#FFFFFF` | Texto sobre violeta |

Variantes por tema: `atc_md_*` (Midnight Purple: `#0B0813`/`#150F22`/`#201733`),
`atc_ds_*` (Deep Space: `#050208`/`#0D0818`/`#171026`, primario `#6D28D9`).
Los aliases `refugio_*` apuntan a la paleta nueva por compatibilidad.

## 3. Temas (`res/values/themes.xml`) — solo presentación

| Tema | Descripción | Fondo |
|---|---|---|
| **AMOLED Violet** (predeterminado) | Negro puro + violetas | `#000000` |
| **Midnight Purple** | Negros violáceos, superficies moradas | `#0B0813` |
| **Deep Space** | Negros profundos y violetas suaves | `#050208` |

- `Theme.Allwars.Splash`: fondo de iluminación radial violeta para la pantalla de inicio.
- `Anim.Allwars`: transiciones de actividad con desvanecido suave.
- `ThemeManager.kt` (nuevo): guarda la preferencia `ui_theme` en `refugio.settings`
  (clave nueva; no altera datos existentes) y aplica el tema antes de
  `super.onCreate` en las 8 actividades. El cambio recrea la actividad.
- Selector visual en **Ajustes → Apariencia** (diálogo de 3 opciones).
- Los colores de navegación inferior, radios y estados derivan de `colorPrimary`/
  `colorAccent`, por lo que los tres temas cambian la apariencia sin tocar lógica.

## 4. Logotipo y recursos gráficos

Logotipo original (NO copia de Signal/SimpleX/Session/Zangi/Proton): **burbuja de
chat con degradado violeta + escudo geométrico + candado**.

| Recurso | Descripción |
|---|---|
| `drawable/ic_logo.xml` | Marca completa (burbuja + escudo + candado) |
| `drawable/ic_launcher_foreground.xml` | Icono adaptativo (viewport 108, escala 1.45) |
| `mipmap-anydpi-v26/ic_launcher(+_round).xml` | Icono adaptativo con **monochrome** (tema oscuro del SO) |
| `drawable/bg_launcher.xml` | Fondo radial del icono de lanzador |
| `drawable/ic_notification.xml` | Icono mono blanco para notificaciones |
| `drawable/ic_shield.xml` | Escudo mono blanco (reutilizado por `MessageService`) |
| `drawable/bg_splash.xml` | Fondo de inicio con glow violeta |
| `docs/screenshots/logo.png`, `launcher_icon.png` | Marca renderizada 512×512 |

Iconografía uniforme (24dp, trazo/fill coherente): `ic_send`, `ic_mic`, `ic_attach`,
`ic_search`, `ic_fingerprint`, `ic_pin`, `ic_appearance`, `ic_network`, `ic_server`,
`ic_privacy`, `ic_backup`, `ic_calls`, `ic_info`, `ic_chat`, `ic_contacts`,
`ic_settings`. Todos los vectores son locales y optimizados (sin recursos externos).

Formas: `bg_gradient_violet`, `bg_gradient_pill`, `bg_bubble_sent` (degradado
`#7C3AED→#9333EA`, esquina inferior derecha cortada), `bg_bubble_received`
(`#1D152B` + borde `#30243F`), `bg_card`, `bg_input_pill`, `bg_search_pill`,
`bg_avatar_circle` (degradado `#6D28D9→#A855F7`), `bg_badge`, `bg_status_pill`,
`bg_glow`, `bg_glass`.

## 5. Registro de cambios visuales por pantalla

### Pantalla principal (conversaciones)
- Encabezado con el nombre nuevo y subtítulo «Mensajería cifrada de extremo a extremo».
- **Píldora de estado de conexión REAL**: modo de red activo (directo/Tor/proxy) leyendo
  `ConnectionManager.mode`/`torStateText()` — sin datos simulados.
- **Búsqueda integrada** que filtra las conversaciones ya cargadas.
- Filas como tarjetas con **avatar circular** (iniciales, degradado violeta), título,
  preview, hora, **badge violeta de no leídos** (99+ en adelante) e indicador de fijada.
- **FAB con degradado violeta** → diálogo con las acciones existentes (invitar por
  enlace, escanear QR, crear grupo).
- Bottom navigation con indicador activo violeta y tinte por tema.

### Conversación
- Cabecera con nombre del chat e indicador «Cifrado de extremo a extremo».
- **Burbujas**: mensajes propios a la derecha con degradado violeta; recibidos a la
  izquierda, violáceos oscuros con borde sutil.
- Hora discreta por mensaje + marca «✓» de envío en los propios.
- Transición de entrada suave al pintar filas (respeta reducción de movimiento).
- Barra de escritura redondeada con botones de adjuntar/micrófono y **botón de envío
  circular violeta**. El previsualizador de adjuntos (📎), borrado con confirmación y
  notas de voz conservan su lógica intacta.

### Autenticación y bienvenida
- Bloqueo: fondo negro, glow violeta, logotipo centrado, campos y botones
  minimalistas (botón de huella con borde violeta). **BiometricPrompt real sin cambios**.
- Splash: logotipo con animación de aparición/escala + nombre y lema (1150 ms;
  0 ms y sin animación si el sistema tiene la escala de animadores a 0).
- Onboarding: tarjeta de identidad, interruptor Material violeta y aviso visible.

### Ajustes
- Filas-tarjeta por categorías con iconos: **Apariencia** (nueva), Red y Tor,
  Servidores, Privacidad, Almacenamiento y copias, Perfiles, Llamadas, Información.
- **Todas las opciones originales conservadas** (mismos IDs y fragmentos).
- Diálogo de temas con las 3 opciones y descripción.

### Invitación, grupos y contactos
- QR sobre tarjeta clara, enlace monoespaciado seleccionable, revocar con acento de
  advertencia; formulario de grupos y lista de miembros con avatares y casillas
  violetas; contactos con avatares y píldora de estado (verificado/no/bloqueado).

## 6. Animaciones y accesibilidad

- Desvanecido en transiciones de actividad (`Anim.Allwars`), aparición del splash y
  pintado de burbujas.
- **Todas las animaciones respetan la reducción de movimiento del sistema**
  (`Settings.Global.ANIMATOR_DURATION_SCALE == 0` → sin delay ni animación),
  centralizado en `ThemeManager.reduceMotion()`.
- Sin servicios externos, sin recursos descargados, sin conexiones adicionales.
- Sin nuevas dependencias ni permisos.

## 7. Verificación de seguridad y compatibilidad

| Aspecto | Estado |
|---|---|
| E2EE (libsignal 0.76.1, X3DH + Double Ratchet + Sender Keys) | ✔ intacto (sin cambios) |
| Cifrado local (SQLCipher, Argon2id, bóveda) | ✔ intacto |
| Biometría (BiometricPrompt + CryptoObject) | ✔ intacta (solo cambia el título visible) |
| Tor embebido / Orbot / SOCKS5 | ✔ intacto |
| Servidores y gestión de claves | ✔ intactos |
| Package `org.refugio.messenger`, scheme `refugio://invite`, IDs de canal, log tags, DBs | ✔ intactos |
| Publicidad/telemetría/rastreadores | ✔ ausentes (sin cambios) |
| Permisos nuevos | ✔ ninguno |
| Dependencias nuevas | ✔ ninguna |
| Código simulado | ✔ ninguno (componentes visuales reconstruidos sobre lógica real) |

## 8. Relación de archivos modificados/creados

**Modificados (46):** `app/build.gradle.kts` (v1.1.0 / 10001), `AndroidManifest.xml`
(temas), `Vault.kt` (título visible), `MessageService.kt` (título de notificación),
`MainActivity.kt`, `SplashActivity.kt`, `ChatActivity.kt`, `ChatsFragment.kt`,
`ContactsFragment.kt`, `GroupCreateActivity.kt`, `InviteActivity.kt`,
`ScanQrActivity.kt`, `LockActivity.kt`, `OnboardingActivity.kt`,
`SettingsFragment.kt` (todos con `ThemeManager.apply` y mejoras de presentación),
`values/colors.xml`, `values/themes.xml`, `values/strings.xml`,
`values-en/strings.xml`, 21 layouts, `mipmap-anydpi-v26/ic_launcher(+_round).xml`,
drawables `ic_chat`, `ic_contacts`, `ic_settings`, `ic_shield`,
`ic_launcher_foreground`.

**Creados:** `ui/ThemeManager.kt`, `layout/activity_splash.xml`, `res/color/`
(`nav_tint`, `radio_tint`, `nav_indicator`), 15 drawables de forma
(`bg_*`), 16 iconos (`ic_*`), `scripts/render_ui_shots.py`,
`docs/screenshots/` (7 renders), este documento.

## 9. Capturas de referencia (`docs/screenshots/`)

> **Nota honesta:** el entorno de compilación no dispone de emulador Android, por lo
> que las imágenes son **renders de referencia** generados programáticamente
> (`scripts/render_ui_shots.py`) con la paleta oficial y los textos reales de la app.
> No son capturas de un dispositivo real.

| Archivo | Pantalla |
|---|---|
| `splash.png` | Inicio con logotipo y glow |
| `lock.png` | Bloqueo con acceso por contraseña y huella |
| `chats.png` | Lista de conversaciones (búsqueda, badges, FAB, estado) |
| `chat.png` | Conversación con burbujas E2EE |
| `settings.png` | Ajustes en tarjetas por categorías |
| `logo.png` / `launcher_icon.png` | Marca e icono de lanzador |

## 10. Informe de pruebas

| Suite | Comando | Resultado |
|---|---|---|
| Protocolo (refimpl) | `cd tools/refimpl && PYTHONPATH=. ../../.venv/bin/python -m pytest tests -q` | **26/26 ✔** |
| Servidor | `cd server && ../.venv/bin/python -m pytest tests -q` | **9/9 ✔** |
| Android (14 tests: vectores de protocolo, Signal, formato de copia) | CI `gradle :app:testDebugUnitTest` | **14/14 ✔** (run `48389824071`) |
| Compilación APK | CI `gradle :app:assembleRelease` + zipalign/apksigner | **✔** `app-release.apk` en el Release v1.1.0 |
| Consistencia de recursos (referencias `@color/@drawable/@string/@style` e IDs) | guion local de verificación | **✔ sin referencias rotas** |

## 11. Limitación de firma (importante)

El APK se firma con un almacén generado por ejecución de CI (`refugio-ci.jks`);
no se dispone de la clave original de la aplicación ya instalada. Por tanto:

- La versión v1.1.0 **no puede instalarse encima** de una instalación previa firmada
  con otra clave sin desinstalar antes, y **no se debe desinstalar** la app existente
  sin exportar antes una copia de seguridad (**Ajustes → Copias de seguridad →
  Exportar**, formato `RMP-BAK`), porque se perderían los datos locales cifrados.
- Si se conserva el mismo almacén `refugio-ci.jks` entre releases (incluido como asset
  del Release), las actualizaciones futuras sí serán directas.
