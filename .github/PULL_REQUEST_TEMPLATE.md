## Qué
<!-- Descripción breve y concreta de los cambios realizados. -->

## Por qué
<!-- Contexto, motivación o problema que resuelve este PR. -->

## Cómo
<!-- Decisiones técnicas, archivos o módulos clave modificados. -->

## Evidencia
comando: `<!-- ej. cd server && ruff check . && pytest -q | ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug -->`
No verificado: <!-- Indicar explícitamente qué no se verificó o "Nada pendiente" si todo fue validado. -->

## Riesgo y rollback
<!-- Impacto potencial, migraciones o pasos para revertir de forma segura. -->

## Checklist de higiene y seguridad (AGENTS.md)
- [ ] Revisé `git diff --cached --stat` y no hay archivos locales ni de IDE (`.env`, `.venv/`, `.idea/`, `local.properties`, `*.jks`, `keystore.properties`, SQLite).
- [ ] Sin credenciales ni pares usuario/clave literales en código, tests o fixtures (GitGuardian).
- [ ] Gates locales en verde (`ruff check .` + `pytest` en `server/`; `lintDebug` + `testDebugUnitTest` + `assembleDebug` en `app/` cuando aplique).

Closes #
