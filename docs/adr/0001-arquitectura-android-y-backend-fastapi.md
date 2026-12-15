# ADR-0001: Cliente Android Nativo Offline-First + Backend FastAPI en Railway Separado

- **Estado:** Aceptada
- **Fecha:** 2026-12-15
- **Contexto:** `deptos` existe como sistema web basado en microservicios Node.js/Next.js + MongoDB + Redis + Puppeteer (`Mobinake/deptos`) desplegado en Railway. Se requiere construir un port nativo Android (`deptos-android`) para que el dueño (`owner`) y su colaborador (`collaborator`) administren propiedades, contratos, inquilinos, alquileres y documentos desde el teléfono con capacidad offline-first y despliegue independiente.

## Decisiones

1. **Cliente Android nativo (MAD) en lugar de WebView o wrapper multiplataforma**
   - Stack: Kotlin 2.2.x, Jetpack Compose + Material 3, Navigation Compose type-safe, Hilt + KSP, Room + KSP, DataStore, Retrofit + OkHttp, WorkManager y Android Keystore.
   - Permite usar Room como *Single Source of Truth* (SSOT) para consultar y editar propiedades, contratos e inquilinos sin señal, generar PDFs locales sin depender de un servidor Chrome headless, compartir comprobantes vía `FileProvider` / WhatsApp y proteger tokens JWT en Android Keystore.

2. **Backend dedicado en FastAPI + PostgreSQL (`server/`)**
   - En lugar de acoplar el cliente móvil a los múltiples microservicios Node/Mongo existentes, se construye una API REST JSON tipada en `server/` con FastAPI, SQLAlchemy 2.0, Alembic, Pydantic v2 y JWT (`PyJWT` + `argon2-cffi`).
   - Preserva fielmente las reglas de negocio de `deptos` (`CONTEXT.md`: roles `owner`/`collaborator`, `PROPERTY_KINDS`, pipeline de 7 pasos de alquileres en `Decimal`, recálculo en cascada de saldos, depósito en garantía y preservación de `vat_ratio`/`discount` en renovaciones), con transacciones ACID en PostgreSQL y soporte nativo de sincronización móvil (`updated_at`, `updated_since`, `Idempotency-Key`).

3. **PDFs nativos en Android + SMTP opcional en `server/` (sin Puppeteer ni portal OTP)**
   - Se excluye el portal de inquilinos OTP (`webapps/tenant` / `tenantapi`) por alcance (app interna para dueño y colaborador).
   - La generación de PDFs (avisos de renta, recibos y contratos) se traslada al cliente Android usando `android.graphics.pdf.PdfDocument` + `FileProvider`, eliminando el costo de memoria y contenedor de Chromium/Puppeteer. El servidor conserva soporte opcional de SMTP para enviar correos cuando la organización lo configure.

4. **Segundo proyecto independiente en Railway (`deptos-android-api`)**
   - Se crea un proyecto Railway separado con su propio PostgreSQL gestionado y servicio `api`, totalmente aislado de la instancia web `deptos` en producción.

## Consecuencias

- **Positivas:** infraestructura liviana (1 servicio `api` + 1 `Postgres` en lugar de 6+ servicios), cálculos financieros en `Decimal` con transacciones ACID, contrato OpenAPI limpio (`/docs`) y cero riesgo sobre la instalación web `deptos` existente.
- **Negativas / Trade-offs:** las reglas financieras (pipeline de 7 pasos y renovaciones) deben mantenerse fielmente replicadas y cubiertas por tests en `server/` según `docs/DOMAIN_AND_PARITY.md`, y no se comparten datos en vivo con la base MongoDB de `deptos` web sin un eventual importador.
