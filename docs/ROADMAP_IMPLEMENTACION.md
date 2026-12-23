# Roadmap de Implementación — `deptos-android`

Plan incremental por fases para construir el cliente Android nativo (`app/`) y el backend FastAPI (`server/`) a partir del dominio de `deptos`.

---

## Fase 0 — Bootstrap, Documentación y Servidor Base *(Completada)*
- [x] Crear repositorio privado `Mobinake/deptos-android` con flujo `dev -> main` y workflow de cierre automático de issues en `dev`.
- [x] **#1** Documentación fundacional: `CONTEXT.md`, `README.md`, `docs/ARCHITECTURE_ANDROID.md`, `docs/DOMAIN_AND_PARITY.md`, `docs/API_CONTRACT.md`, `docs/ROADMAP_IMPLEMENTACION.md` y ADR-0001.
- [x] **#2** Bosquejo del servidor `server/` con FastAPI, SQLAlchemy 2, Alembic (`users` y `realms`), PyJWT + Argon2, `Dockerfile`, tests base y despliegue en Railway (`deptos-android-api` + PostgreSQL) con `docs/RAILWAY.md`.

## Fase 1 — Auth, Organización, Propiedades, Contratos y Shell Android *(Completada)*
- [x] **#5 — Bloque 01 (Server)**: Auth (`signup` inicial único o admin seed, `login` con lockout 5/30min `429`, `refresh` rotativo, `logout` con `token_version`, `change-password`, `/auth/me`), RBAC (`owner` vs `collaborator`), CRUD de `Realm` y gestión de colaborador (`member2`).
- [x] **#6 — Bloque 02 (Android)**: Scaffold MAD (`app/`, Kotlin 2.2.x, Compose M3 Edge-to-Edge, Hilt + KSP, Room + KSP, Retrofit + OkHttp, Android Keystore AES-GCM, `TokenAuthenticator` con `Mutex`), Login, Onboarding de organización/signup, Ajustes (moneda/locale/URL debug) y gestión de colaborador.
- [x] **#7 — Bloque 03 (Server)**: CRUD de `properties` (`PROPERTY_KINDS`, estado ocupado/vacante), `leases` (periodicidad y `auto_renew`), checklist `/todos`, `updated_since` e `Idempotency-Key`.
- [x] **#8 — Bloque 04 (Android)**: Módulos Offline-First de Propiedades y Plantillas de Contratos sobre Room SSOT + cola `PendingSyncOpEntity` + `SyncWorker` (`WorkManager`) y manejo de conflictos `409`.

## Fase 2 — Inquilinos, Depósitos en Garantía, Renovaciones y Buscador *(Completada)*
- [x] **#9 — Bloque 05 (Server)**: CRUD de `tenants` + `tenant_contacts` + `tenant_properties`, movimientos de Depósito en Garantía (`security_deposit` y `security_deposit_refund`), renovación de contratos preservando `vat_ratio` y `discount`, y `/sync/pull` + `/sync/push`.
- [x] **#10 — Bloque 06 (Android)**: Ficha completa de Inquilino offline-first (contactos, propiedades asignadas con renta/expensas, depósitos en garantía y renovación).
- [x] **#11 — Bloque 07 (Server + Android)**: Buscador global (`Room` + `GET /api/v1/search`) y alertas de contratos próximos a vencer (`near-renewal`).

## Fase 3 — Alquileres, Motor de Cálculo de Saldos y Pagos *(Completada)*
- [x] **#12 — Bloque 08 (Server)**: Pipeline determinista de 7 pasos en `Decimal` (`base` → `debts` → `discounts` → `vats` → `balance` → `payments` → `total`), generación/recálculo en cascada y registro/edición de pagos con `Idempotency-Key`.
- [x] **#13 — Bloque 09 (Android)**: Pantalla mensual de Alquileres (`YYYY/MM`), filtros por estado (`paid`, `partially_paid`, `unpaid`), desglose de período y registro de pagos online-only.
- [x] **#14 — Bloque 10 (Server + Android)**: Ajustes manuales (`debts`/`discounts` de período), liquidación final y terminación/cierre de contrato con devolución de depósito y liberación de propiedades.

## Fase 4 — Dashboard, Contabilidad CSV, Documentos, PDFs, WhatsApp y SMTP *(Completada)*
- [x] **#15 — Bloque 11 (Server)**: Endpoints de Dashboard (KPIs, ocupación, top morosos), Actividad Anual, Contabilidad anual y exportaciones CSV seguras contra CSV injection.
- [x] **#16 — Bloque 12 (Android)**: Dashboard principal (KPIs + checklist `todos` + resumen mensual), Actividad Anual por inquilino y descarga/compartición de CSVs vía `FileProvider`.
- [x] **#17 — Bloque 13 (Server)**: CRUD de `templates` y `documents` (multipart + vencimiento + soft-delete), configuración SMTP cifrada en `Realm`, envío opcional de avisos/recibos e historial `EmailLog`.
- [x] **#18 — Bloque 14 (Android)**: Gestión de documentos (Photo/Document Picker con copia a `filesDir`), generación nativa de PDFs (`PdfDocument` + `FileProvider` para Aviso de Renta, Recibo de Pago y Contrato), envío por WhatsApp (`wa.me`) y notificaciones locales (`POST_NOTIFICATIONS`).

## Fase 5 — Calidad, Hardening y Release `v1.0.0` *(Completada)*
- [x] **#19 — Bloque 15 (Server + Android)**: GitHub Actions CI (`ruff` + `alembic` + `pytest` contra PostgreSQL en `server/`; `lintDebug` + `testDebugUnitTest` + `assembleDebug` en `app/`), tests de migraciones Room, `ViewModel` + `Turbine` + `MockWebServer` e integración FastAPI.
- [x] **#20 — Bloque 16 (Android)**: Hardening R8/ProGuard, firma release fuera de Git (`keystore.properties` / variables de entorno), pipeline automático de GitHub Releases (`v1.0.0`) y guía `docs/RELEASE.md`.
- [x] **#72 — Ordenamiento del repositorio (`v1.0.0`)**: Templates de PR e Issues, `dependabot.yml`, `release.yml`, `CHANGELOG.md` y documentación actualizada.

## Mejoras `v1.1.0` *(Completada)*
- [x] **#42** Centro de Recordatorios WhatsApp (server + Android).
- [x] **#43** Verificación previa de borrado (`delete-check`) y aviso de duplicados (server + Android).
- [x] **#44** Ciclo de vida de colaboradores: edición, suspensión, reactivación y cambio de contraseña (server + Android).
- [x] **#45** Logo y pie institucional en PDFs/organización, series de recibos correlativas, métodos de pago configurables y pagos parciales/múltiples (server + Android).
- [x] **#46** Soporte multi-idioma Español/Portugués con selector en Ajustes.
- [x] **#75** Reducción de consumo de minutos en GitHub Actions.

## Mejoras `v1.2.0` *(Completada)*
- [x] **#88–#124** Jerarquía de propiedades edificio → piso → unidad (`#92`), duplicación rápida (`#93`), búsqueda/filtros por edificio en Alquileres (`#94`) e Inquilinos (`#99`), mejoras de validación, accesibilidad y copy (`#96`, `#98`, `#100`–`#111`, `#123`–`#124`) y correcciones de backend y Android (`#88`–`#91`, `#95`, `#97`, `#119`, `#121`–`#122`).
- [x] **#127–#131** Bucle de mejora UI/UX (Olas 1–5 y ajustes finales): Design System Material 3 y navegación (`#127`), rediseño de Dashboard/Recordatorios/Actividad con `PullToRefreshBox` (`#128`), modularización y `ModalBottomSheet` en Alquileres (`#129`), modularización de Inquilinos y optimización de Propiedades/Contratos (`#130`) y pulido de Auth, Ajustes y pantallas secundarias (`#131`).
