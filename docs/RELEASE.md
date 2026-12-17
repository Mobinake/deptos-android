# Guía de Release — Deptos Android

Este documento describe el proceso operativo completo para compilar, firmar, verificar y publicar un release de **Deptos Android** (`app/`), tanto de forma local como mediante el flujo automático de GitHub Releases.

---

## 1. Versionado (`vX.Y.Z`)

1. Toda versión publicada sigue SemVer con prefijo `v` en el tag de Git (`vX.Y.Z`, por ejemplo `v1.0.0`) y **sin** prefijo `v` en `app/build.gradle.kts`:
   ```kotlin
   defaultConfig {
       applicationId = "com.deptos.android"
       minSdk = 26
       targetSdk = 37
       versionCode = 1
       versionName = "1.0.0"
   }
   ```
2. **Reglas obligatorias antes de crear un tag**:
   - Incrementar `versionCode` de forma estrictamente monotónica en cada build distribuible (`1`, `2`, `3`, ...).
   - Actualizar `versionName` (`"X.Y.Z"`).
   - El workflow [`.github/workflows/release.yml`](../.github/workflows/release.yml) **aborta** si el tag (`vX.Y.Z`) sin el prefijo `v` no coincide exactamente con `versionName` en `app/build.gradle.kts`.
   - En `buildTypes.release` se mantienen `isMinifyEnabled = true`, `isShrinkResources = true` y `releaseBaseUrl = "https://api-production-093469f0.up.railway.app/"`.

---

## 2. Firma local y configuración de `keystore.properties`

### 2.1 Ubicación recomendada del keystore

El keystore de producción se guarda **fuera del repositorio**, en:

```text
~/.deptos-app/deptos-release.jks
```

Si necesitás generar uno nuevo desde cero (solo para una app nueva sin instalaciones previas):

```bash
mkdir -p ~/.deptos-app
chmod 700 ~/.deptos-app

keytool -genkeypair -v \
  -keystore ~/.deptos-app/deptos-release.jks \
  -alias deptos-release \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000

chmod 600 ~/.deptos-app/deptos-release.jks
```

### 2.2 Archivo `keystore.properties` en la raíz del proyecto

`app/build.gradle.kts` lee la configuración de firma desde `keystore.properties` en la raíz del repositorio (ignorado por `.gitignore`) y, como fallback por cada clave, desde variables de entorno:

| Propiedad en `keystore.properties` | Variable de entorno equivalente | Descripción |
| :--- | :--- | :--- |
| `storeFile` | `DEPTOS_KEYSTORE_PATH` | Ruta al archivo `.jks` |
| `storePassword` | `DEPTOS_KEYSTORE_PASSWORD` | Contraseña del keystore |
| `keyAlias` | `DEPTOS_KEY_ALIAS` | Alias de la clave de firma |
| `keyPassword` | `DEPTOS_KEY_PASSWORD` | Contraseña de la clave |

Ejemplo de `keystore.properties` (usar valores reales únicamente en el archivo local, **nunca** en Git):

```properties
storeFile=/home/tu_usuario/.deptos-app/deptos-release.jks
storePassword=********
keyAlias=deptos-release
keyPassword=********
```

Asegurá permisos restrictivos:

```bash
chmod 600 keystore.properties
```

### 2.3 Guardia fail-fast de Gradle

`app/build.gradle.kts` incluye una validación en `gradle.taskGraph.whenReady`: si se ejecuta cualquier tarea de `:app` cuyo nombre contenga `Release` y falta alguna propiedad/variable o no existe el archivo `.jks`, Gradle aborta inmediatamente con `GradleException`. Nunca se firma un build release silenciosamente con la clave `debug`.

> [!CAUTION]
> **Nunca** commitees `keystore.properties`, archivos `*.jks` / `*.keystore` ni imprimas contraseñas en logs o terminal. Verificá siempre `git status` antes de commitear.

---

## 3. Resguardo y backups del keystore

Perder el archivo `deptos-release.jks` o sus contraseñas **impide publicar actualizaciones** sobre instalaciones existentes con el mismo `applicationId` (`com.deptos.android`), obligando a desinstalar y perder datos locales de Room.

Recomendaciones mínimas de resguardo:
1. Guardar una copia cifrada de `~/.deptos-app/deptos-release.jks` y de las contraseñas/alias en un gestor de contraseñas confiable (por ejemplo Bitwarden/1Password/KeePassXC).
2. Mantener al menos un backup offline cifrado en almacenamiento externo separado de la máquina de desarrollo.
3. Registrar el SHA-256 del keystore y los fingerprints del certificado (`apksigner verify --print-certs`) para poder verificar que una copia restaurada corresponde a la clave original.

---

## 4. Compilación y verificación local

Podés compilar usando `keystore.properties` en la raíz del repo o pasando las 4 variables de entorno `DEPTOS_KEYSTORE_*`:

```bash
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export JAVA_HOME="${JAVA_HOME:-/ruta/a/tu/jdk-21}" # ej. JBR de Android Studio

# Compilar APK y AAB firmados con R8 habilitado
./gradlew :app:assembleRelease :app:bundleRelease --no-daemon
```

Los artefactos generados quedan en:
- `app/build/outputs/apk/release/app-release.apk`
- `app/build/outputs/bundle/release/app-release.aab`
- `app/build/outputs/mapping/release/mapping.txt`

### 4.1 Verificar firma del APK (`apksigner`)

```bash
BUILD_TOOLS="$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
"$BUILD_TOOLS/apksigner" verify --print-certs app/build/outputs/apk/release/app-release.apk
```

Confirmá que el comando finaliza sin errores y que el DN/SHA-256 del certificado coincide con tu keystore de producción (no con `Android Debug`).

### 4.2 Verificar `network_security_config` y atributos del APK (`aapt2`)

En builds release con `optimizeReleaseResources`, AGP acorta las rutas internas dentro de `res/`. Resolvé primero la ruta empaquetada de `xml/network_security_config` y luego inspeccionala:

```bash
NSC_PATH=$("$BUILD_TOOLS/aapt2" dump resources app/build/outputs/apk/release/app-release.apk \
  | awk '/xml\/network_security_config/{found=1; next} found && /\(file\)/{for(i=1;i<=NF;i++) if($i ~ /^res\//){print $i; exit}}')
"$BUILD_TOOLS/aapt2" dump xmltree \
  --file "$NSC_PATH" \
  app/build/outputs/apk/release/app-release.apk
```

Confirmá que:
- `cleartextTrafficPermitted` es `false` tanto en `base-config` como en `domain-config`.
- El dominio configurado es `api-production-093469f0.up.railway.app` (sin permitir tráfico HTTP plano en release).
- También podés inspeccionar el manifest empaquetado con `"$BUILD_TOOLS/aapt2" dump badging app/build/outputs/apk/release/app-release.apk` para confirmar `versionCode`, `versionName` (`1.0.0`) y `package: name='com.deptos.android'`.

---

## 5. Flujo automático de GitHub Releases

El pipeline [`.github/workflows/release.yml`](../.github/workflows/release.yml) automatiza la verificación, compilación, firma y publicación.

### 5.1 Secrets requeridos en GitHub Actions

Configurar en **Settings → Secrets and variables → Actions → Repository secrets**:

| Secret | Contenido |
| :--- | :--- |
| `ANDROID_KEYSTORE_BASE64` | Archivo `deptos-release.jks` codificado en Base64 en una sola línea |
| `ANDROID_KEYSTORE_PASSWORD` | Contraseña del keystore (`storePassword`) |
| `ANDROID_KEY_ALIAS` | Alias de la clave (`keyAlias`) |
| `ANDROID_KEY_PASSWORD` | Contraseña de la clave (`keyPassword`) |

Para generar `ANDROID_KEYSTORE_BASE64` sin imprimirlo en historial ni guardarlo en el repo:

```bash
base64 -w 0 ~/.deptos-app/deptos-release.jks
```

### 5.2 Triggers y modos de ejecución

1. **Publicación automática por tag** (`push` de `v*.*.*`):
   - A partir de `main` actualizado y verde, crear y pushear el tag:
     ```bash
     git tag -a v1.0.0 -m "Release v1.0.0"
     git push origin v1.0.0
     ```
2. **Ejecución manual (`workflow_dispatch`)**:
   - `tag_name` *(opcional)*: tag a validar/publicar (ej. `v1.0.0`). En `dry_run: true`, si se omite, toma `v<versionName>` desde `app/build.gradle.kts`.
   - `prerelease` *(boolean, default `false`)*: marca el release como pre-release (también se activa automáticamente si el tag contiene `-`, ej. `v1.0.0-rc.1`).
   - `dry_run` *(boolean, default `false`)*: ejecuta verificación, build release y verificación de firma, pero **no** publica un GitHub Release; en su lugar sube `release-assets/` como workflow artifact por 14 días.

### 5.3 Etapas del pipeline

1. **Job `verify`**:
   - Verifica que el tag coincida con `versionName` en `app/build.gradle.kts`.
   - Ejecuta los gates de `server/`: `ruff check .`, `alembic upgrade head` contra PostgreSQL 18 y `python -m pytest -q`.
   - Ejecuta los gates de Android: `./gradlew :app:lintDebug :app:testDebugUnitTest --no-daemon`.
2. **Job `release`** (`needs: verify`):
   - Valida que los 4 secrets `ANDROID_KEYSTORE_*` existan y no estén vacíos.
   - Decodifica el keystore en `$RUNNER_TEMP/deptos-release.jks` (`chmod 600`) y lo elimina al finalizar con `if: always()`.
   - Compila `./gradlew :app:assembleRelease :app:bundleRelease --no-daemon` con variables `DEPTOS_KEYSTORE_*`.
   - Verifica la firma con `apksigner verify --print-certs`.
   - Empaqueta `release-assets/`:
     - `deptos-<version>.apk`
     - `deptos-<version>.aab`
     - `deptos-<version>-mapping.txt`
     - `SHA256SUMS.txt`
   - Publica el GitHub Release con `gh release create` + `--generate-notes` + tabla de checksums SHA-256 (o sube el artifact en `dry_run`).

---

## 6. Checklist de smoke test en dispositivo físico

Antes de dar por aprobado un release en producción, instalar `deptos-<version>.apk` en un dispositivo Android físico (`minSdk 26+`) y verificar:

- [ ] **Instalación y arranque**: el APK firmado instala sin advertencias de firma debug y abre en cold start sin crashes.
- [ ] **Conexión HTTPS a producción**: iniciar sesión contra `https://api-production-093469f0.up.railway.app/` y confirmar que las peticiones responden correctamente (sin error de cleartext ni de certificados).
- [ ] **Navegación y serialización (R8)**: recorrer Propiedades, Contratos, Inquilinos (incluyendo abrir ficha por ID), Alquileres, Dashboard, Documentos, Plantillas, Correos y Ayuda para confirmar que las rutas `@Serializable` y DTOs `kotlinx.serialization` funcionan bajo minificación R8.
- [ ] **Persistencia Room y sync offline-first**: crear o editar una entidad con modo avión activo, verificar estado pendiente en UI, reconectar internet y confirmar que `SyncWorker` (`@HiltWorker`) sincroniza sin errores.
- [ ] **Operaciones financieras online-only**: registrar un pago o ajuste en un período de alquiler y verificar recálculo e idempotencia.
- [ ] **Generación de PDF y compartir**: generar un recibo o liquidación PDF y abrir el chooser del sistema (`FileProvider`) / envío por WhatsApp.
- [ ] **Notificaciones y WorkManager**: conceder permiso de notificaciones (Android 13+) y confirmar que la programación periódica no falla.
- [ ] **Integridad del release**: verificar localmente el hash del APK descargado contra `SHA256SUMS.txt` (`sha256sum -c SHA256SUMS.txt`).
