# Deptos Android (`deptos-android`)

[![CI](https://github.com/Mobinake/deptos-android/actions/workflows/ci.yml/badge.svg)](https://github.com/Mobinake/deptos-android/actions/workflows/ci.yml)
[![Release](https://github.com/Mobinake/deptos-android/actions/workflows/release.yml/badge.svg)](https://github.com/Mobinake/deptos-android/actions/workflows/release.yml)
[![Latest Release](https://img.shields.io/github/v/release/Mobinake/deptos-android?display_name=tag)](https://github.com/Mobinake/deptos-android/releases/latest)

Port nativo **Android (Kotlin + Jetpack Compose)** y backend **API REST (FastAPI + PostgreSQL)** de **Gestión de Edificios (`deptos`)**, orientado al **dueño (`owner`) y su colaborador (`collaborator`)**, con arquitectura **offline-first** para operación inmobiliaria diaria y consistencia transaccional en la nube vía Railway.

> **Versión actual:** `v1.2.0` (Fases 0 a 5, mejoras `#42`–`#46`, jerarquía y correcciones `#88`–`#124` y el bucle de mejora UI/UX `#127`–`#131` completados). El detalle de avances y próximos hitos se sigue en [`docs/ROADMAP_IMPLEMENTACION.md`](docs/ROADMAP_IMPLEMENTACION.md) y [`CHANGELOG.md`](CHANGELOG.md).

## Estructura del repositorio

```text
deptos-android/
├── .github/
│   ├── ISSUE_TEMPLATE/               # Formularios de reporte de bugs y solicitudes
│   ├── workflows/                    # CI (ci.yml) y Releases (release.yml)
│   ├── PULL_REQUEST_TEMPLATE.md      # Plantilla de PR alineada con AGENTS.md
│   ├── dependabot.yml                # Actualizaciones semanales (actions, pip, gradle)
│   └── release.yml                   # Categorías de notas de release autogeneradas
├── app/                              # Cliente Android nativo (Kotlin + Jetpack Compose)
├── docs/
│   ├── adr/
│   │   └── 0001-arquitectura-android-y-backend-fastapi.md
│   ├── API_CONTRACT.md               # Contrato REST /api/v1/*
│   ├── ARCHITECTURE_ANDROID.md       # Stack MAD, capas UDF, Room SSOT, WorkManager y seguridad
│   ├── DOMAIN_AND_PARITY.md          # Matriz de paridad deptos -> Android, permisos y entidades
│   ├── RAILWAY.md                    # Proyecto Railway deptos-android-api
│   ├── RELEASE.md                    # Guía operativa de firma, compilación y GitHub Releases
│   └── ROADMAP_IMPLEMENTACION.md     # Plan incremental Fase 0 a Fase 5 y post-v1.0.0
├── gradle/                           # Wrapper y catálogo de versiones (libs.versions.toml)
├── server/                           # Backend FastAPI + SQLAlchemy 2 + Alembic + PostgreSQL
│   ├── alembic/
│   ├── app/
│   ├── tests/
│   ├── Dockerfile
│   ├── entrypoint.sh
│   ├── pyproject.toml
│   ├── requirements.txt
│   └── requirements-dev.txt
├── AGENTS.md                         # Flujo Git del repo (dev -> main + ramas cortas)
├── CHANGELOG.md                      # Historial de versiones (Keep a Changelog)
├── CONTEXT.md                        # Glosario canónico de dominio (deptos + sync Android)
└── README.md                         # Visión general, stacks, comandos y documentación
```

## Stack

| Componente | Tecnología |
| :--- | :--- |
| **Cliente Android (`app/`)** | Kotlin 2.2.10, AGP 9.5.3, Jetpack Compose BOM `2026.02.01` + Material 3, Navigation Compose 2.10.2 type-safe (`kotlinx.serialization` 1.9.0), Hilt 2.60.1 + KSP 2.3.7, Room 2.8.5 + KSP, Preferences DataStore 1.3.0, Retrofit 3.0.0 + OkHttp 5.3.2, WorkManager 2.11.0, Coil 3.3.0, Android Keystore, `PdfDocument` + `FileProvider` |
| **Backend API (`server/`)** | Python 3.12+, FastAPI, Starlette, Uvicorn, SQLAlchemy 2.0, Alembic, Pydantic Settings v2, `psycopg` v3, `python-multipart`, PyJWT, Argon2 (`argon2-cffi`), `cryptography` |
| **Base de datos** | PostgreSQL (Railway en producción y service container en CI / SQLite en tests unitarios rápidos) |
| **Infraestructura y CI/CD** | Railway (`deptos-android-api` + PostgreSQL) y GitHub Actions (`ci.yml` + `release.yml`) |

## Documentación

| Documento | Contenido |
| :--- | :--- |
| [`CONTEXT.md`](CONTEXT.md) | Glosario canónico del dominio `deptos` y conceptos de sincronización Android |
| [`AGENTS.md`](AGENTS.md) | Reglas de ramas (`dev -> main`), issues, Conventional Commits y PRs |
| [`CHANGELOG.md`](CHANGELOG.md) | Registro histórico de cambios por versión |
| [`docs/ARCHITECTURE_ANDROID.md`](docs/ARCHITECTURE_ANDROID.md) | Arquitectura MAD, capas, Process Death, Offline-First, PDFs nativos y seguridad |
| [`docs/DOMAIN_AND_PARITY.md`](docs/DOMAIN_AND_PARITY.md) | Paridad con `deptos` web, matriz `owner` vs `collaborator` y mapeo PostgreSQL ↔ Room |
| [`docs/API_CONTRACT.md`](docs/API_CONTRACT.md) | Contrato REST `/api/v1/*`, códigos de error, paginación y estrategia de sync |
| [`docs/RAILWAY.md`](docs/RAILWAY.md) | Configuración de despliegue en Railway (`api` + `Postgres`) |
| [`docs/RELEASE.md`](docs/RELEASE.md) | Versionado, firma release, R8/ProGuard y pipeline automático de GitHub Releases |
| [`docs/ROADMAP_IMPLEMENTACION.md`](docs/ROADMAP_IMPLEMENTACION.md) | Estado de implementación por fases (0–5) y mejoras post-`v1.0.0` |
| [`docs/adr/0001-arquitectura-android-y-backend-fastapi.md`](docs/adr/0001-arquitectura-android-y-backend-fastapi.md) | Decisión arquitectónica: Android nativo offline-first + FastAPI en Railway separado |

## Desarrollo local

### Backend (`server/`)

```bash
cd server
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt -r requirements-dev.txt
cp .env.example .env

# Migraciones (SQLite local si no definís DATABASE_URL de Postgres)
alembic upgrade head

# Levantar API local
uvicorn app.main:app --reload --host 0.0.0.0 --port 8000

# Lint y tests
ruff check .
pytest -q
```

### Cliente Android (`app/`)

Requiere JDK 21+ y Android SDK (`ANDROID_HOME`):

```bash
./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug --no-daemon
```

## Releases

Los releases se generan automáticamente desde GitHub Actions (`.github/workflows/release.yml`) al publicar un tag `vX.Y.Z` (o vía `workflow_dispatch`), previa validación del tag contra `versionName`, firma con keystore release y publicación de APK, AAB, `mapping.txt` y `SHA256SUMS.txt`. Consultá el procedimiento completo en [`docs/RELEASE.md`](docs/RELEASE.md) y el detalle de cambios en [`CHANGELOG.md`](CHANGELOG.md).
