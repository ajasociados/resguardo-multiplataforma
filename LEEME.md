# Resguardo (antes VigenteDOC)

Bóveda de **documentos personales** con avisos de vencimiento. Funciona en **iPhone, iPad, Mac y Android**. Nació de la sección Documentos de Travels2World, pero es una app aparte y sirve para todo tipo de documentos, no solo los de viaje.

- Apple: `do.ajasociados.vigentedoc` · Android: `rd.ajasociados.vigentedoc` · AJ Asociados
- Icono: documento blanco con una huella azul-verde sobre fondo azul noche (`Icon/make-icon.swift`).
- La carpeta del proyecto y los identificadores siguen con el nombre VigenteDOC para no perder los datos ya instalados.

## Qué hace

| Pestaña | Contenido |
|---|---|
| **Documentos** | Resumen de toda la familia (vigentes / por vencer / vencidos) e **Identidades**: una fila por persona (tú y cada familiar). Al tocarla se abren todos sus documentos uno debajo del otro, con sus datos, fotos o PDF y un botón «Compartir» para cada uno (`Apple/App/People.swift`; en Android aún con pestañas). Búsqueda en todos los documentos. Tipos agrupados por categoría: Identidad, Viaje, Vehículo, Salud, Hogar y compras, Estudios y trabajo, Finanzas y legal, Otros (27 tipos). Cada documento lleva número, quién lo emite, fecha de emisión, fecha de vencimiento, notas y archivos: escaneo con la cámara (iPhone: VisionKit; Android: escáner de Google), fotos o PDF. **Compartir varios**: un solo PDF con los documentos elegidos y una portada opcional. **Android (1.5)**: «Escanear y leer»: cámara con silueta de pasaporte o tarjeta que lee la MRZ (TD1/TD2/TD3, ML Kit en el teléfono, `Mrz.kt`, `IdScan.kt`), detecta el tipo (P pasaporte, I cédula, V visa) y, si hay NFC, abre el chip con BAC/PACE y lee DG1, DG2 (foto, JPEG o JPEG 2000), DG11 y DG12 (`ChipReader.kt`, JMRTD; JPEG 2000 con JJ2000 en `Jp2.kt`). El detalle muestra la plantilla de pasaporte/tarjeta con la foto del chip. **Compartir/recibir por NFC** entre dos Android (HCE con AID propio F0+«RESGUARDO», 45 s, `NfcShare.kt`, `NfcScreens.kt`). Pruebas: `cd Android && ./gradlew testDebugUnitTest`. |
| **Vigencia** | El próximo vencimiento destacado y los documentos con fecha, del más urgente al más lejano (vencidos, este mes, menos de 6 meses, vigentes). La pestaña muestra cuántos están vencidos o vencen este mes. |
| **Mi ficha** | **Completar automáticamente**: en iPhone, desde tu tarjeta de contacto y la app Salud (Salud manda si un dato está en los dos); en Mac, desde «Mi tarjeta»; en Android, desde la tarjeta que elijas (o la tarjeta «Yo» si tiene datos) (`ProfileImport.kt`; sin Health Connect: Google Play exige cuenta de organización a las apps con funciones de salud). Los familiares de tu tarjeta pasan a contactos de emergencia. Datos personales y de salud (tipo de sangre, sexo, estatura, peso, alergias, medicamentos, condiciones) y contactos de emergencia (buscador por nombre o número, o a mano, con botón para llamar). **Ficha de emergencia** para compartir o imprimir. |
| **Ajustes** | Bloqueo, avisos (y su hora), idioma (automático, español, inglés), sincronización iPhone ↔ Mac por iCloud Drive (solo Apple). |

**Familia**: arriba de Documentos, Vigencia y Mi ficha hay una pestaña por persona (tú y cada familiar: esposa, hijos, madre…). Cada perfil tiene su ficha, sus contactos de emergencia y sus documentos, con los mismos avisos (el aviso dice de quién es). Vigencia puede mostrar a toda la familia junta. Botón ⋯ › **Enviar el perfil**: crea un archivo `.resguardo` (ficha, contactos y, si se elige, documentos con fotos y PDF; contraseña opcional con cifrado ChaCha20-Poly1305). Quien lo abre en Resguardo lo recibe como pestaña nueva; si se reenvía, se actualiza. En Apple (`Apple/App/Family.swift`) y Android (`Family.kt`), con el mismo formato: un perfil hecho en uno se abre en el otro (Android necesita la versión 9 o más reciente para los perfiles con contraseña).

**Privacidad**: la app se bloquea al abrirla y al salir de ella (Face ID / Touch ID / huella o el código del dispositivo). En iPhone el contenido se tapa en el selector de apps; en Android no se permiten capturas. Todo se guarda solo en el dispositivo (en iPhone, cifrado con el bloqueo del dispositivo). No hay cuentas ni servidores.

**Avisos**: 6, 3 y 1 mes antes de que venza cada documento, una semana antes y el mismo día, a la hora elegida (9:00 por defecto). Si ya faltan menos de 6 meses, avisa una vez enseguida. El mensaje trae un consejo según el tipo (pasaporte, seguros, licencia…).

## Compilar

```bash
./apple.sh mac        # app de Mac en dist/Resguardo.app
./apple.sh sim        # simulador de iPhone
./apple.sh device     # iPhone conectado (requiere Apple ID en Xcode)
./android.sh          # dist/Resguardo.apk (y la instala si hay un teléfono conectado)
./android.sh emulador # emulador de Android
```

Android firma con `Android/keystore.properties` (fuera de git) y la clave de subida `../keys-seguras/resguardo-release.jks` (alias `resguardo`). Para Google Play: `cd Android && ./gradlew bundleRelease` y copiar el `.aab` a `dist/`. Todo lo de la ficha (textos, política de privacidad, gráficos, respuestas de Play Console) está en `Play/` (`Play/LEEME-PLAY.txt`).

## Carpetas
- `Apple/` — proyecto Xcode, un solo código SwiftUI para iOS y macOS (`Apple/App/`).
- `Android/` — Kotlin + Jetpack Compose (`rd.ajasociados.vigentedoc`).
- `Icon/` — `swift Icon/make-icon.swift Icon` crea `icon-1024.png` (iPhone/Android) e `icon-mac-1024.png` (Mac).

## Pendiente / ideas
- Android: Health Connect se quitó en la 1.4 (Google Play rechazó la app por declararse médica desde una cuenta personal). Volver a usarlo solo con cuenta de organización.
- App de escritorio para Windows y Linux (como Travels2World/Escritorio).
- Sincronización de Android (p. ej. Google Drive) y entre Android y Apple.
- Más idiomas (hoy español e inglés).

## iPhone y Mac: escaneo de pasaportes y NFC (2026-11-27)
- Editor › «Escanear y leer (MRZ y chip)» (iPhone): cámara con silueta de pasaporte o cédula, lee la MRZ con Vision
  (en el dispositivo). En Mac: «Leer los datos de una foto del documento».
- Plantilla tipo pasaporte en el detalle (`DocumentTemplate.swift`), con la foto del chip o un avatar.
- Chip (BAC/PACE, DG1/DG2/DG11/DG12) con NFCPassportReader (SPM, solo iPhone) y «Recibir por NFC» desde un Android
  (`ChipNFC.swift`, mismo protocolo que NfcShare.kt). **Apagado** (`ChipNFC.enabled = false`): el Apple ID gratuito no
  admite el permiso NFC. Con la cuenta de pago: `enabled = true` y añadir a VigenteDOC.entitlements
  `com.apple.developer.nfc.readersession.formats` = [TAG]. El iPhone no puede enviar por NFC (Apple no lo permite).
- El titular (`Holder`) va en el JSON igual que en Android (birthDate «AAAA-MM-DD», photo = archivo del documento).

## Copia de seguridad cifrada (Ajustes › Copia de seguridad)
Un archivo `.resguardo` con todo (ficha, familia, documentos, fotos y PDF), igual en Android (`Backup.kt`) y Apple (`Backup.swift`):
`RESGUARDO-COPIA\n` · u32 largo · cabecera JSON · partes (u32 largo · nonce 12 · AES-256-GCM · etiqueta 16).
Clave PBKDF2-HMAC-SHA256 (contraseña UTF-8 NFC, sal 16 bytes, 600 000 vueltas). Cada parte autentica cabecera + número + «última».
Parte 0 = datos en JSON (formato de Apple); el resto, un archivo cada una. Restaurar descifra y comprueba todo en una carpeta
aparte antes de reemplazar nada. Pruebas: `BackupTest.kt` (incluye leer copias hechas por la app de Apple) y `BackupFile.selfTest()`.
