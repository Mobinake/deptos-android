# Changelog

Todos los cambios relevantes de este proyecto se documentan en este archivo.

El formato está basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/),
y este proyecto adhiere a [Versionado Semántico](https://semver.org/lang/es/).

## [Unreleased]

## [1.1.0] - 2026-12-18

### Agregado
- **Centro de Recordatorios WhatsApp (`#42`)**: listado consolidado de recordatorios de cobro en backend (`GET /api/v1/reminders/whatsapp`, migración `0008_reminders_whatsapp`) y pantalla Android para envío rápido por WhatsApp.
- **Seguridad operativa y prevención de errores (`#43`)**: endpoints `delete-check` para propiedades, contratos e inquilinos (migración `0009_delete_checks`) y aviso de posibles duplicados antes de crear o borrar registros.
- **Ciclo de vida de colaboradores (`#44`)**: edición de datos, suspensión/reactivación y restablecimiento de contraseña de colaboradores desde backend (migración `0010_member_lifecycle`) y Android.
- **Comprobantes, identidad visual y medios de pago (`#45`)**: logo y pie institucional en organización/PDFs, series correlativas de recibos, métodos de pago configurables con borrado lógico y pagos parciales/múltiples (migraciones `0011_invoice_series_payments` y `0012_payment_method_delete`).
- **Soporte multi-idioma (`#46`)**: selector Español / Portugués en Ajustes y localización reactiva en Android.

### Corregido
- Uso de `LocalConfiguration.current` en `LocalizedContent` para aplicar correctamente el idioma seleccionado (`#46`).
- Hallazgos de revisión de código en módulos `#42`–`#45` (rondas 1 a 3).

### Cambiado
- Optimización de GitHub Actions (`ci.yml`) para reducir el consumo de minutos de CI (`#75`).
- Actualización del contrato REST en `docs/API_CONTRACT.md` con los endpoints de `#42`–`#45`.

## [1.0.0] - 2026-12-17

### Agregado
- **Backend FastAPI (`server/`)**:
  - Servidor base con FastAPI, SQLAlchemy 2.0, Alembic, PostgreSQL (`psycopg` v3), PyJWT, Argon2 (`argon2-cffi`) y despliegue en Railway (`#2`).
  - Autenticación completa (`signup`, `login` con bloqueo 5/30 min `429`, `refresh` rotativo, `logout` con `token_version`, `change-password`, `/auth/me`), RBAC (`owner` vs `collaborator`), CRUD de `Realm` y gestión de colaborador (`#5`).
  - CRUD de propiedades (`PROPERTY_KINDS`, estado ocupado/vacante), plantillas de contrato (`leases`), checklist `/todos`, `updated_since` e `Idempotency-Key` (`#7`).
  - CRUD de inquilinos (`tenants`, `tenant_contacts`, `tenant_properties`), movimientos de depósito en garantía, renovación de contratos y endpoints `/sync/pull` + `/sync/push` (`#9`), además de buscador global y alertas `near-renewal` (`#11`).
  - Motor determinista de cálculo de alquileres y pagos en `Decimal` con `Idempotency-Key` (`#12`), ajustes manuales, liquidación final y cierre de contrato (`#14`).
  - Dashboard (KPIs, ocupación, top morosos), actividad anual, contabilidad anual y exportaciones CSV seguras contra CSV injection (`#15`).
  - CRUD de `templates` y `documents` (multipart, vencimiento, soft-delete), configuración SMTP cifrada en `Realm`, envío de correos e historial `EmailLog` (`#17`).
- **Cliente Android nativo (`app/`)**:
  - Scaffold MAD con Kotlin 2.2.x, Jetpack Compose + Material 3, Navigation Compose type-safe, Hilt + KSP, Room + KSP, Retrofit 3 + OkHttp 5, Android Keystore AES-GCM y `TokenAuthenticator` (`#6`).
  - Módulos offline-first sobre Room SSOT + `PendingSyncOpEntity` + `SyncWorker` (`WorkManager`) para propiedades y contratos (`#8`), inquilinos, depósitos y renovaciones (`#10`), y buscador global con alertas de vencimiento (`#11`).
  - Módulo mensual de alquileres y pagos online-only (`#13`), ajustes de alquileres, liquidación final y cierre de contrato (`#14`).
  - Dashboard con KPIs, checklist, actividad anual y exportación CSV vía `FileProvider` (`#16`).
  - Gestión de documentos, generación nativa de PDFs (`PdfDocument` + `FileProvider`), envío por WhatsApp (`wa.me`), correos SMTP y notificaciones locales (`#18`).
  - Mejoras de UX y accesibilidad: onboarding guiado (`#33`), `PasswordField`, tema oscuro y accesibilidad (`#41`), pantalla de ayuda (`#32`), navegación con iconos y deep-links (`#34`), formularios con secciones, IME y confirmación de descarte (`#37`), buscador global y filtros/ordenamiento (`#35`), cobro rápido y previews en alquileres (`#38`), `DatePicker` M3 y selectores legibles (`#36`), confirmaciones y atajos de contacto (`#40`), y formato de moneda, snackbars y estado offline/sync (`#39`).
- **Calidad, CI/CD y Releases**:
  - Suites de tests en `server/` (dashboard, accounting, migración 0007, documents, content sync) y `app/` (ViewModels, notificaciones, sync, WhatsApp y alertas de vencimiento) (`#62`–`#66`).
  - Workflow de CI en GitHub Actions para `server/` (`ruff`, `alembic`, `pytest` contra PostgreSQL) y `app/` (`lintDebug`, `testDebugUnitTest`, `assembleDebug`) (`#19`).
  - Hardening R8/ProGuard, firma release fuera de Git, pipeline automático de GitHub Releases (`v*.*.*`) y guía `docs/RELEASE.md` (`#20`).
  - Templates de PR e Issues, `dependabot.yml`, `release.yml` y actualización de documentación para `v1.0.0` (`#72`).

### Corregido
- Correcciones de ocupación dinámica, checklist de inquilino y sync de propiedades en servidor (`#25`, `#26`, `#28`) y cálculo de `top_debtors` sin doble conteo (`#62`, `#63`).
- Correcciones de IME, estado de propiedades, drawer y UI en Android (`#27`), e I/O de streams y archivos en `Dispatchers.IO` (`#71`).
- Múltiples rondas de hardening y revisión en sesión, auth, sync y arquitectura durante Fases 1 y 2.

[Unreleased]: https://github.com/Mobinake/deptos-android/compare/v1.1.0...HEAD
[1.1.0]: https://github.com/Mobinake/deptos-android/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/Mobinake/deptos-android/releases/tag/v1.0.0
