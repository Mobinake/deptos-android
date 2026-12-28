# Reglas de Flujo Git — `deptos-android`

Este repositorio sigue el ciclo **`dev -> main` con ramas cortas hacia `dev`**:

## 1. Ramas y protección de `main`
- **`main` es producción**: nunca commitear ni pushear directo a `main`, nunca ejecutar `git checkout main` ni `gh pr merge` sobre `main` (los releases `dev -> main` los decide y mergea el usuario).
- **`dev` es integración**: toda tarea o issue nuevo se desarrolla en una rama corta creada desde `dev` actualizada (`feat/...`, `fix/...`, `docs/...`, `chore/...`).
- **Merge de la rama corta a `dev`**: el agente abre el PR hacia `dev` con gates locales en verde (`ruff check .` + `pytest` en `server/`; `assembleDebug` + `testDebugUnitTest` en `app/` cuando aplique), checks externos en verde (**GitGuardian**) y sin conflictos (`MERGEABLE`). El CI automático de GitHub Actions (`ci.yml`) corre únicamente en PRs hacia `main` (`dev -> main`) para ahorrar minutos. Todos los merges (tanto ramas cortas a `dev` como releases `dev -> main`) los realiza el usuario desde GitHub y luego se borra la rama corta.
- **Releases a producción**: se integran mediante Pull Request `dev -> main` (`--base main --head dev`) con `Closes #N` por cada issue incluido en el lote. El usuario elige el momento y acepta el merge.
- **Antes de arrancar el bloque siguiente**: `git checkout dev && git pull --ff-only` y confirmar que el bloque anterior está mergeado y que `dev` sigue verde. Si `dev` no está mergeado, no se abre la rama del bloque siguiente.

## 2. Issues, Commits y PRs
- Todo cambio lógico lleva un **issue abierto en GitHub antes del primer commit**.
- Usar **Conventional Commits en español** (`tipo(alcance): descripción (#N)`) incluyendo `Closes #N` en el footer cuando aplique.
- **Cierre de issues**: `Closes #N` es obligatorio en el cuerpo del PR hacia `dev` y en el PR `dev -> main`. GitHub cierra automáticamente los issues referenciados al mergear `dev -> main` (rama por defecto); si necesitás cerrar un issue antes al integrarse en `dev`, cerralo manualmente con `gh issue close N -c "..."`.
- Formato obligatorio de body en PRs (en español):
  - `## Qué`
  - `## Por qué`
  - `## Cómo`
  - `## Evidencia` (comando reproducible y declaración explícita de `No verificado:`)
  - `## Riesgo y rollback`
  - `Closes #N` (en el PR hacia `main` para cierre automático en GitHub)
- Guardar cuerpos de commits y PRs en el directorio `scratch/` de la conversación, nunca dentro del repositorio.

## 3. Higiene de commits (Android + Server)
- Verificar `git diff --cached --stat` antes de commitear y `git show --stat` después.
- Nunca commitear secretos (`.env`, `*.jks`, `*.keystore`, `keystore.properties`), archivos locales del IDE (`.idea/misc.xml`, `.idea/deploymentTargetSelector.xml`, `local.properties`), `.venv/`, `.railway/` ni bases SQLite locales.
- **GitGuardian escanea cada PR y bloquea el merge**: prohibido dejar pares usuario/clave literales en código, tests o fixtures. En tests se generan con `secrets.token_urlsafe()` (Python) o `UUID.randomUUID()` (Kotlin); las credenciales reales solo por variables de entorno.
- En el cliente Android futuro, revisar cambios no intencionales en `gradle/wrapper/*` y `gradlew*`.

## 4. Artefacto de Release (APK/AAB)
- Al incrementar `versionName`/`versionCode` en `app/build.gradle.kts` o preparar cambios funcionales importantes para un release (`dev -> main`), es obligatorio recompilar y verificar el artefacto local antes de publicar (seguir skill global `release-artifact`):
  1. Compilar localmente con `JAVA_HOME` (JDK 21): `./gradlew :app:assembleRelease :app:bundleRelease`.
  2. Ejecutar gates y smoke test del APK compilado.
  3. Validar versión, frescura (`mtime >= último commit relevante`), firma (`apksigner`) y generar `SHA256SUMS.txt` con:
     `python3 ~/.gemini/config/skills/release-artifact/scripts/verify_release_artifact.py --repo . --write-sums <dir>`
  4. Nunca commitear `.apk`, `.aab` ni `mapping.txt` en Git. Tras aprobación explícita del usuario, publicar en GitHub Releases (`gh release create vX.Y.Z`) adjuntando `deptos-X.Y.Z.apk`, `deptos-X.Y.Z.aab`, `deptos-X.Y.Z-mapping.txt` y `SHA256SUMS.txt`.
