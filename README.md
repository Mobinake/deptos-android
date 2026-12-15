# Deptos Android (`deptos-android`)

Port nativo **Android (Kotlin + Jetpack Compose)** y backend **API REST (FastAPI + PostgreSQL)** de **Gestión de Edificios (`deptos`)**, orientado al **dueño (`owner`) y su colaborador (`collaborator`)**, con arquitectura **offline-first** para operación inmobiliaria diaria y consistencia transaccional en la nube vía Railway.

> **Estado actual:** Fase 0 (Bootstrap, documentación fundacional y bosquejo de servidor FastAPI). El detalle de avances se sigue en [`docs/ROADMAP_IMPLEMENTACION.md`](docs/ROADMAP_IMPLEMENTACION.md).

## Estructura del repositorio

```text
deptos-android/
├── AGENTS.md                         # Flujo Git del repo (dev -> main + ramas cortas)
├── CONTEXT.md                        # Glosario canónico de dominio (deptos + sync Android)
├── README.md                         # Visión general, stacks y comandos rápidos
├── app/                              # Cliente Android (Kotlin + Compose) [Fase 1+]
├── docs/
│   ├── ARCHITECTURE_ANDROID.md       # Stack MAD, capas UDF, Room SSOT, WorkManager y seguridad
│   ├── DOMAIN_AND_PARITY.md          # Matriz de paridad deptos -> Android, permisos y entidades
│   ├── API_CONTRACT.md               # Contrato REST /api/v1/* (implementado vs planificado)
│   ├── ROADMAP_IMPLEMENTACION.md     # Plan incremental Fase 0 a Fase 5
│   ├── RAILWAY.md                    # Proyecto Railway deptos-android-api (Fase 0 / #2)
│   └── adr/
│       └── 0001-arquitectura-android-y-backend-fastapi.md
└── server/                           # Backend FastAPI + SQLAlchemy 2 + Alembic + PostgreSQL
    ├── Dockerfile
    ├── entrypoint.sh
    ├── requirements.txt
    ├── requirements-dev.txt
    ├── alembic/
    ├── app/
    └── tests/
```

## Stack objetivo

| Componente | Tecnología |
| :--- | :--- |
| **Cliente Android (Fase 1+)** | Kotlin 2.2.x, Jetpack Compose + Material 3, Navigation Compose type-safe (`kotlinx.serialization`), Hilt + KSP, Room + KSP, Preferences DataStore, Retrofit 3 + OkHttp 5, WorkManager, Coil, Android Keystore, `PdfDocument` + `FileProvider` |
| **Backend API (`server/`)** | Python 3.12+ (3.14 en local), FastAPI, SQLAlchemy 2.0, Alembic, Pydantic Settings v2, `psycopg` v3, PyJWT, Argon2 (`argon2-cffi`), Uvicorn |
| **Base de datos** | PostgreSQL (Railway en producción / SQLite en tests unitarios del servidor) |
| **Infraestructura** | Proyecto independiente en Railway: `deptos-android-api` (servicios `api` + `Postgres`) |

## Documentación

| Documento | Contenido |
| :--- | :--- |
| [`CONTEXT.md`](CONTEXT.md) | Glosario canónico del dominio `deptos` y conceptos de sincronización Android |
| [`AGENTS.md`](AGENTS.md) | Reglas de ramas (`dev -> main`), issues, Conventional Commits y PRs |
| [`docs/ARCHITECTURE_ANDROID.md`](docs/ARCHITECTURE_ANDROID.md) | Arquitectura MAD, capas, Process Death, Offline-First, PDFs nativos y seguridad |
| [`docs/DOMAIN_AND_PARITY.md`](docs/DOMAIN_AND_PARITY.md) | Paridad con `deptos` web, matriz `owner` vs `collaborator` y mapeo PostgreSQL ↔ Room |
| [`docs/API_CONTRACT.md`](docs/API_CONTRACT.md) | Contrato REST `/api/v1/*`, códigos de error, paginación y estrategia de sync |
| [`docs/ROADMAP_IMPLEMENTACION.md`](docs/ROADMAP_IMPLEMENTACION.md) | Fases de implementación del cliente Android y backend |
| [`docs/adr/0001-arquitectura-android-y-backend-fastapi.md`](docs/adr/0001-arquitectura-android-y-backend-fastapi.md) | Decisión arquitectónica: Android nativo offline-first + FastAPI en Railway separado |

## Arranque rápido del servidor (`server/`, a partir de #2)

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

# Tests y lint
ruff check .
pytest -v
```

## Arranque rápido del cliente Android (`app/`, a partir de Fase 1)

Requerirá JDK 21+ y Android SDK (`ANDROID_HOME`):

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```
