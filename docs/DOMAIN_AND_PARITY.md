# Dominio y Paridad Funcional (`deptos` web → `deptos-android`)

Este documento establece qué funcionalidades de **Gestión de Edificios (`deptos`)** se portan al cliente móvil Android orientado al **dueño (`owner`) y su colaborador (`collaborator`)**, en qué prioridad y cómo se mapean permisos y entidades.

---

## 1. Matriz de paridad funcional

| Módulo en `deptos` (Node/Next.js/Mongo) | En `deptos-android` | Prioridad | Notas específicas del port móvil |
| :--- | :--- | :--- | :--- |
| **Auth Dueño y Onboarding** (`/signup`, `/signin`, `/forgotpassword`, `/resetpassword`, `/changepassword`) | **Sí** (sin reset por correo en MVP; cambio de clave autenticado sí) | Fase 1 | Sustituye cookies + Redis por JWT (`access` + `refresh`) + lockout `429` en PostgreSQL. Primer alta (`signup`) crea el primer dueño (`owner`) y cierra el registro público automáticamente cuando ya existe dueño (igual que `deptos`), o se provisiona por env `DEPTOS_ADMIN_*`. |
| **Organización (`Realm`) y Acceso (`owner` + `collaborator`)** (`/settings/landlord`, `/settings/billing`, `/settings/access`) | **Sí** | Fase 1 | Configuración de nombre, datos societarios, dirección, banco, moneda (default `PYG` `₲`), idioma (`es`), zona horaria (`America/Asuncion`), y alta/baja de 1 colaborador (`member2`) por parte del dueño (`member1`). |
| **Checklist de configuración inicial (`todos`)** (`/todo`) | **Sí** | Fase 1 / 4 | Guía inicial: crear contrato, crear propiedad, crear inquilino (bloqueado hasta tener los dos anteriores) y configurar SMTP (opcional). |
| **Propiedades** (`/properties`) | **Sí** | Fase 1 | 8 tipos (`PROPERTY_KINDS`), jerarquía opcional edificio/piso/unidad (`parent_id`, `floor`), superficie, teléfono, `digicode`, dirección, precio base y estado ocupado/vacante. **Offline-first**. |
| **Plantillas de Contratos (`leases`)** (`/settings/contracts`) | **Sí** | Fase 1 | Nombre, `number_of_terms`, `time_range` (`hours`..`years`), `active`, `auto_renew`. **Offline-first**. |
| **Inquilinos, Contactos y Depósito en Garantía** (`/tenants`) | **Sí** | Fase 2 | Persona o empresa, contactos, asignación de propiedades con renta y expensas por rango de fechas, IVA, descuento, depósito esperado/recibido/devuelto y renovación de contrato. **Offline-first**. |
| **Buscador Global y Alertas de Renovación** (`/dashboard/contracts/near-renewal`) | **Sí** | Fase 2 | Búsqueda local instantánea en Room + `GET /api/v1/search` y vista de contratos próximos a vencer (`7` días / configurable). |
| **Alquileres y Pagos** (`/rents`, `/rents/payment/:id/:term`) | **Sí** | Fase 3 | Listado mensual (`YYYY/MM`), cálculo determinista en 7 pasos en `Decimal`, registro/edición de pagos, deudas/descuentos del período, liquidación final y terminación de contrato. **Escrituras online-only**. |
| **Dashboard y Actividad Anual** (`/dashboard`, `/rentalactivity/:year`) | **Sí** | Fase 4 | KPIs de ocupación, ingresos cobrados vs pendientes, top morosos y grilla/resumen anual por inquilino. |
| **Contabilidad y Exportaciones CSV** (`/accounting/:year`, `/csv/*`) | **Sí** | Fase 4 | Liquidación anual y exportación CSV (`incoming`, `outgoing`, `settlements`, `accounting`) segura contra CSV injection + `FileProvider`. |
| **Plantillas y Documentos** (`/settings/contracts/:id`, documentos de inquilino) | **Sí** | Fase 4 | Carga de archivos (`PickVisualMedia` / `OpenDocument`), vencimiento, soft-delete y documentos de texto. |
| **PDFs (Aviso de Renta, Recibo, Contrato)** (`services/pdfgenerator`) | **Sí (nativo Android)** | Fase 4 | Reemplaza Puppeteer/Chromium por generación nativa con `android.graphics.pdf.PdfDocument` + `FileProvider` (funciona offline) + envío rápido por WhatsApp (`wa.me`). |
| **Correo SMTP** (`services/emailer`, `/settings/email`, `/emails`) | **Sí (opcional)** | Fase 4 | SMTP configurable por `owner` en el `Realm`; envío opcional de avisos/recibos desde `server/` y registro en `EmailLog`. |
| **Portal de Inquilinos OTP** (`webapps/tenant`, `services/tenantapi`) | **Excluido** | N/A | Decisión explícita: app enfocada en **dueño y colaborador**. |
| **Multi-organización múltiple** | **Simplificado (1 Realm activo por cuenta)** | N/A | Modelo `owner` + `collaborator` sobre la organización administrada, con soporte en esquema para `realm_id`. |

---

## 2. Matriz de permisos por rol

Respeta la separación de responsabilidades de `deptos` (`member1` = `owner` vs `member2` = `collaborator`):

| Capacidad / Recurso | `owner` (`member1`) | `collaborator` (`member2`) |
| :--- | :---: | :---: |
| **Ver y editar datos de la Organización (`Realm`) y Banco** | Sí | **No** *(solo lectura)* |
| **Gestionar acceso (invitar / revocar `collaborator`)** | Sí | **No** |
| **Configurar servidor SMTP y probar envío** | Sí | **No** |
| **Ver y crear/editar/eliminar Propiedades (`Property`)** | Sí | Sí |
| **Ver y crear/editar/eliminar Plantillas de Contrato (`Lease`)** | Sí | Sí |
| **Ver, crear, editar, renovar, terminar y eliminar Inquilinos (`Tenant`)** | Sí | Sí |
| **Ver Alquileres y registrar/editar Pagos, Deudas y Descuentos** | Sí | Sí |
| **Ver Dashboard, Actividad Anual, Contabilidad y exportar CSV** | Sí | Sí |
| **Gestionar Documentos, Plantillas, generar PDFs y enviar correos/WhatsApp** | Sí | Sí |
| **Cambiar su propia contraseña y ver su perfil** | Sí | Sí |

> **Regla crítica de UI + API**: el cliente Android oculta o deshabilita opciones exclusivas de `owner` según el rol y `permissions[]` devueltos por `GET /api/v1/auth/me`, pero **el backend FastAPI valida cada permiso en cada endpoint** (defensa en profundidad).

---

## 3. Mapeo lógico PostgreSQL (`server/`) ↔ Room (`app/`)

| Tabla PostgreSQL (`server/`) | Entidad Room (`app/`) | Clave primaria / Sync |
| :--- | :--- | :--- |
| `users` | `UserSessionEntity` | `id` (`INTEGER` servidor) + rol en `Realm` |
| `realms` | `RealmEntity` | `id` (`INTEGER` servidor), caché local |
| `properties` | `PropertyEntity` | `local_id` (UUID) + `server_id` (nullable), `sync_status`, `updated_at` |
| `leases` | `LeaseEntity` | `local_id` + `server_id`, `sync_status`, `updated_at` |
| `tenants` + `tenant_contacts` + `tenant_properties` + `security_deposit_entries` | `TenantEntity`, `TenantContactEntity`, `TenantPropertyEntity`, `SecurityDepositEntity` | `local_id` + `server_id`, FKs locales en cascada, `sync_status`, `updated_at` |
| `rents` + `rent_payments` + `rent_line_items` | `RentEntity`, `RentPaymentEntity` | Caché de lectura por `(tenant_local_id, term)`; escritura online-only |
| `templates` + `documents` + `email_logs` | `TemplateEntity`, `DocumentEntity` | Caché local + rutas en `filesDir` |
| *(solo local)* | `PendingSyncOpEntity` | Cola ordenada para `WorkManager` (`idempotency_key`, `entity_type`, `payload_json`, `retry_count`) |
