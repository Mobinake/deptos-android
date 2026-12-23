# Contrato API REST v1 — `deptos-android`

Especificación del contrato HTTP JSON entre el cliente Android (`app/`) y el backend FastAPI (`server/`).

> **Estado actual (`v1.2.0`):** están implementados `GET /health`, `GET /api/v1/info`, Auth (`/api/v1/auth/*`), Organización y miembros (`/api/v1/realm*`, `POST /api/v1/realm/test-smtp`), Propiedades (`/api/v1/properties*`), Plantillas de Contrato (`/api/v1/leases*`), Checklist (`/api/v1/todos`), Inquilinos y contactos (`/api/v1/tenants*`), Depósitos en Garantía (`/api/v1/tenants/{id}/deposits`), Renovación (`/api/v1/tenants/{id}/renew`), Terminación con liquidación final (`/api/v1/tenants/{id}/terminate`), Alquileres, pagos y ajustes manuales (`/api/v1/rents/*`), Buscador global (`GET /api/v1/search`), Dashboard (`GET /api/v1/dashboard/contracts-near-renewal`, `GET /api/v1/dashboard/summary`, `GET /api/v1/dashboard/activity/{year}`), Contabilidad y exportación CSV (`GET /api/v1/accounting/{year}`, `GET /api/v1/csv/{report}/{year}`), Plantillas documentales (`/api/v1/templates*`), Documentos (`/api/v1/documents*`, incluida subida multipart y descarga), Correos (`POST /api/v1/emails/send`, `GET /api/v1/emails`) y Sync (`POST /api/v1/sync/pull`, `POST /api/v1/sync/push`, con `templates` y `documents`). Además: Recordatorios WhatsApp (`GET /api/v1/reminders/whatsapp`, con montos formateados con separador de miles vía `_format_amount`, p. ej. `₲ 1.470.000`, y períodos en formato `MM/YYYY` desde `#128`), verificación previa de borrado (`GET /api/v1/properties/{id}/delete-check`, `GET /api/v1/leases/{id}/delete-check`, `GET /api/v1/tenants/{id}/delete-check`) y aviso de duplicados en propiedades/inquilinos, ciclo de vida de colaboradores (`PATCH /api/v1/realm/members/{user_id}`, `POST .../activate`, `POST .../deactivate`, `POST .../password`, filtro `include_inactive`), identidad en documentos (`logo_url`, `document_footer` en `GET/PATCH /api/v1/realm`), series de recibos y métodos de pago (`/api/v1/realm/receipt-series`, `/api/v1/realm/payment-methods`) y pagos/depósitos con método de pago personalizado (`payment_method`, datos de recibo en la respuesta).

---

## 1. Convenciones globales

- **Prefijo base:** `/api/v1` (salvo `/health` en raíz).
- **Formato:** JSON UTF-8 (`Content-Type: application/json`), fechas/horas en **ISO-8601 UTC** (`2026-12-15T18:00:00Z`) o fecha civil `YYYY-MM-DD` según corresponda.
- **Montos monetarios:** serializados como string decimal exacto (ej. `"1500000.00"` o `"1500000"` según moneda) validados y operados en el servidor con `decimal.Decimal` (nunca `float` binario).
- **Porcentajes (`vat_ratio`):** expresados en escala porcentual `0` a `100` como string decimal (ej. `"10.00"` para 10% de IVA, `"21.00"` para 21%). El servidor divide `vat_ratio / 100` al calcular el impuesto; nunca enviar fracciones decimales como `"0.10"` para representar 10%.
- **Períodos (`term`):** entero `YYYYMMDDHH` compatible con `deptos` (ej. `2026120100` para diciembre 2026 mensual).
- **Autenticación:** `Authorization: Bearer <access_token>` (JWT HS256). Refresh mediante token rotativo en `POST /api/v1/auth/refresh`.
- **Paginación:** `?limit=50&offset=0` → `{ "items": [...], "total": N, "limit": 50, "offset": 0 }`.
- **Delta Sync:** parámetro `?updated_since=<ISO-8601 UTC>` en listados mutables offline + endpoint unificado `/api/v1/sync/pull`.
- **Idempotencia:** cabecera `Idempotency-Key: <UUID>` en escrituras de sync y obligatoria en operaciones financieras online-only (`payments`, `adjustments`, `terminate`).

### Formato estándar de errores

```json
{
  "error": {
    "code": "CONFLICT_PROPERTY_OCCUPIED",
    "message": "La propiedad ya está asignada a un contrato activo en ese rango de fechas.",
    "details": {
      "property_id": 12
    }
  }
}
```

Códigos HTTP esperados:
- `400` / `422`: error de validación de esquema o regla de dominio.
- `401`: token ausente, expirado o revocado (`token_version` / refresh usado).
- `403`: permiso insuficiente (`collaborator` intentando acción exclusiva de `owner`).
- `404`: recurso inexistente o perteneciente a otro `Realm`.
- `409`: conflicto de unicidad, propiedad ocupada, eliminación con dependencias activas o conflicto de concurrencia (`FAILED_CONFLICT`).
- `429`: lockout por intentos fallidos en login (incluye `Retry-After`).

---

## 2. Inventario de endpoints

### 2.1 Meta y salud *(Fase 0 — #2)*

| Método | Ruta | Auth | Descripción |
| :--- | :--- | :--- | :--- |
| `GET` | `/health` | Pública | `200 {"status":"ok","database":"ok"}` o `503` si falla `SELECT 1`. |
| `GET` | `/api/v1/info` | Pública | Metadatos del servicio (`service`, `version`, `environment`, `timezone`, `currency`, `currency_symbol`, `locale`, `modules`). |

### 2.2 Autenticación y acceso *(Fase 1 — #3)*

| Método | Ruta | Permiso | Descripción |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/auth/signup/status` | Pública | Indica si el alta inicial de dueño está habilitada (`open: true\|false`). |
| `POST` | `/api/v1/auth/signup` | Pública (solo si `open`) | Crea primer `owner` y su `Realm` inicial; cierra registro público luego. |
| `POST` | `/api/v1/auth/login` | Pública | `{email, password}` → `TokenResponse {access_token, refresh_token, expires_in, user}`. Lockout `429` tras 5 fallos / 30 min. |
| `POST` | `/api/v1/auth/refresh` | Pública (refresh) | `{refresh_token}` → rota refresh token y emite nuevo par. |
| `POST` | `/api/v1/auth/logout` | Bearer | `{refresh_token}` → revoca refresh e incrementa `token_version`. |
| `POST` | `/api/v1/auth/change-password` | Bearer | `{current_password, new_password}` → `204` e invalida sesiones previas. |
| `GET` | `/api/v1/auth/me` | Bearer | Perfil actual, `realm_id`, `role` (`owner` \| `collaborator`) y `permissions[]`. |

### 2.3 Organización (`Realm`) y Colaborador *(Fase 1 — #3)*

| Método | Ruta | Permiso | Descripción |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/realm` | `realm.view` | Datos de la organización (datos fiscales, dirección, banco, moneda, locale, timezone, estado SMTP sin password). |
| `PATCH` | `/api/v1/realm` | `realm.manage` (`owner`) | Actualiza datos de organización, moneda/símbolo, locale, timezone, banco o SMTP. |
| `POST` | `/api/v1/realm/test-smtp` | `realm.manage` (`owner`) | Prueba conexión SMTP y envía correo de prueba. |
| `GET` | `/api/v1/realm/members` | `realm.view` | Lista `owner` y `collaborator` (si existe). |
| `POST` | `/api/v1/realm/members` | `realm.manage_members` (`owner`) | Crea o vincula colaborador (`member2`: `email`, `firstname`, `lastname`, `password`). |
| `DELETE` | `/api/v1/realm/members/{user_id}` | `realm.manage_members` (`owner`) | Revoca al colaborador y sus sesiones activas. |

### 2.4 Propiedades, Plantillas de Contrato y Checklist *(Fase 1 — #5)*

| Método | Ruta | Permiso | Descripción |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/properties` | `property.view` | Listado paginado con `?q=`, `?kind=`, `?status=occupied\|vacant`, `?parent_id=`, `?floor=`, `?updated_since=`. |
| `POST` | `/api/v1/properties` | `property.write` | Crea propiedad (valida `PROPERTY_KINDS`, jerarquía opcional `parent_id`/`floor` y soporta `Idempotency-Key`). |
| `GET` | `/api/v1/properties/{id}` | `property.view` | Detalle de propiedad + contrato ocupante actual si existe. |
| `PATCH` | `/api/v1/properties/{id}` | `property.write` | Actualización parcial. |
| `DELETE` | `/api/v1/properties/{id}` | `property.write` | Rechaza con `409` si tiene inquilino activo o histórico vinculado según política. |
| `GET` | `/api/v1/leases` | `lease.view` | Listado paginado de plantillas de contrato (`?active=`, `?updated_since=`). |
| `POST` | `/api/v1/leases` | `lease.write` | Crea plantilla de contrato (`number_of_terms`, `time_range`, `auto_renew`). |
| `GET` | `/api/v1/leases/{id}` | `lease.view` | Detalle de plantilla. |
| `PATCH` | `/api/v1/leases/{id}` | `lease.write` | Actualización parcial. |
| `DELETE` | `/api/v1/leases/{id}` | `lease.write` | Rechaza con `409` si está en uso por inquilinos. |
| `GET` | `/api/v1/todos` | `realm.view` | Checklist de configuración inicial (`setup_contract`, `setup_property`, `setup_tenant`, `setup_email`). |

#### Jerarquía opcional de propiedades (`parent_id` y `floor`, #92)

- **Campos en `PropertyCreateIn` / `PropertyPatchIn` / `PropertyOut` / `PropertyDetailOut`:**
  - `parent_id`: `int | null` (opcional, `>= 1`, FK a `properties.id` con `ON DELETE SET NULL`). Referencia al edificio padre (`type == "building"`) dentro del mismo `Realm`.
  - `floor`: `string | null` (opcional, máx. 40 caracteres; acepta `string` o `int` en entrada y se normaliza a `string` trimmed o `null`, ej. `"PB"`, `"1"`, `"2"`, `"SS1"`).
- **Reglas de validación:**
  - Una propiedad de tipo `"building"` no puede tener `parent_id` (`400 INVALID_PROPERTY_PARENT`).
  - `parent_id` debe existir en el mismo `Realm` (`404 NOT_FOUND`) y corresponder a una propiedad con `type == "building"` (`400 INVALID_PROPERTY_PARENT`).
  - Una propiedad no puede referenciarse a sí misma (`parent_id == id` → `400 INVALID_PROPERTY_PARENT`).
  - No se puede cambiar `type` de un `"building"` que tiene unidades hijas (`409 CONFLICT_PROPERTY_HAS_CHILDREN`).
  - Al eliminar un `"building"`, sus unidades hijas quedan desvinculadas (`parent_id: null`) y actualizan su `updated_at` para propagarse por Delta Sync.
  - En `POST /api/v1/sync/pull`, los edificios (`parent_id == null`) se entregan ordenados antes que sus unidades hijas.
- **Ejemplo JSON (`POST /api/v1/properties` + `GET /api/v1/properties?parent_id=10&floor=2`):**

```json
{
  "id": 25,
  "name": "Depto 2B",
  "type": "apartment",
  "parent_id": 10,
  "floor": "2",
  "price": "1800000.00",
  "status": "vacant"
}
```

### 2.5 Inquilinos, Depósitos y Renovación *(Fase 2 — #7, #9)*

| Método | Ruta | Permiso | Descripción |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/tenants` | `tenant.view` | Listado paginado con `?q=`, `?status=active\|terminated`, `?updated_since=`. |
| `POST` | `/api/v1/tenants` | `tenant.write` | Crea inquilino + contactos + propiedades asignadas + genera grilla inicial de `rents` en transacción (`vat_ratio` en escala porcentual `0–100`, ej. `"10.00"`). |
| `GET` | `/api/v1/tenants/{id}` | `tenant.view` | Ficha completa (contactos, propiedades, depósito, resumen de alquileres). |
| `PATCH` | `/api/v1/tenants/{id}` | `tenant.write` | Actualiza datos, contactos o propiedades y recalcula períodos afectados. |
| `DELETE` | `/api/v1/tenants/{id}` | `tenant.write` | Elimina inquilino sin pagos cerrados o según regla de integridad (`409` si tiene historial bloqueante). |
| `POST` | `/api/v1/tenants/{id}/deposits` | `tenant.write` | Registra entrada o devolución de depósito en garantía (`entry` \| `refund`). |
| `POST` | `/api/v1/tenants/{id}/renew` | `tenant.write` | Renueva el contrato preservando `vat_ratio` y `discount`, extendiendo `end_date` y períodos. |
| `POST` | `/api/v1/tenants/{id}/terminate` | `tenant.write` | Registra `termination_date`, liquidación final y liberación de propiedades. |
| `GET` | `/api/v1/search` | `realm.view` | Buscador global (`?q=`) sobre propiedades, plantillas e inquilinos. |

### 2.6 Alquileres y Pagos *(Fase 3 — #10, #12)*

| Método | Ruta | Permiso | Descripción |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/rents/{year}/{month}` | `rent.view` | Lista todos los alquileres del período mensual con totales y estado (`paid`, `partially_paid`, `unpaid`, `not_due`). |
| `GET` | `/api/v1/rents/tenant/{tenant_id}` | `rent.view` | Historial completo de períodos de un inquilino. |
| `GET` | `/api/v1/rents/tenant/{tenant_id}/{term}` | `rent.view` | Detalle completo de un período (7 pasos: `pre_tax_amounts`, `charges`, `debts`, `discounts`, `vats`, `payments`, `total`). |
| `POST` | `/api/v1/rents/tenant/{tenant_id}/{term}/payments` | `rent.write` | **Online-only + `Idempotency-Key`**: registra pago(s) y recalcula en cascada los `term` posteriores. |
| `PATCH` | `/api/v1/rents/tenant/{tenant_id}/{term}/adjustments` | `rent.write` | **Online-only + `Idempotency-Key`**: agrega/edita `debts` o `discounts` manuales del período y recalcula cascada. |

### 2.7 Dashboard, Contabilidad, Documentos, Correos y Sync *(Fases 1–4)*

| Método | Ruta | Permiso | Descripción |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/dashboard/contracts-near-renewal` | `dashboard.view` | Contratos activos que vencen entre hoy y hoy + `days` (default 7): `tenant_id`, `tenant_name`, `reference`, `end_date`, `days_remaining`, `property_ids`, `property_names`. |
| `GET` | `/api/v1/dashboard/summary` | `dashboard.view` | Conteo de propiedades, ocupación, contratos por vencer (`near-renewal`), cobrado/pendiente del mes y top morosos (`?year=&month=`). |
| `GET` | `/api/v1/dashboard/activity/{year}` | `dashboard.view` | Grilla de actividad anual por inquilino y mes (12 períodos). |
| `GET` | `/api/v1/accounting/{year}` | `accounting.view` | Movimientos consolidados anuales (pagos, expensas, saldos, depósitos). |
| `GET` | `/api/v1/csv/{report}/{year}` | `accounting.view` | Exportación CSV segura (`tenants-incoming`, `tenants-outgoing`, `settlements`, `accounting`). |
| `GET/POST/PATCH/DELETE` | `/api/v1/templates` | `document.write` | CRUD de plantillas documentales (`text` o `file_descriptor`). |
| `GET/POST/PATCH/DELETE` | `/api/v1/documents` | `document.write` | CRUD y descarga/subida multipart de documentos de inquilino. |
| `POST` | `/api/v1/emails/send` | `document.write` | Envía aviso o recibo por correo vía SMTP configurado en el `Realm` y guarda `EmailLog`. |
| `GET` | `/api/v1/emails` | `document.view` | Historial de correos enviados (`EmailLog`). |
| `POST` | `/api/v1/sync/pull` | Bearer | Delta sync unificado desde `since` para `realm`, `properties`, `leases`, `tenants`, `rents`, `templates`, `documents`. |
| `POST` | `/api/v1/sync/push` | Bearer | Envío por lotes de altas/ediciones offline no financieras con `Idempotency-Key` y resolución por ítem (`synced` / `conflict`). |

---

## 3. Matriz RBAC resumida

- `owner`: todos los codenames (`realm.view`, `realm.manage`, `realm.manage_members`, `property.*`, `lease.*`, `tenant.*`, `rent.*`, `dashboard.view`, `accounting.view`, `document.*`).
- `collaborator`: todos los codenames operativos excepto `realm.manage` y `realm.manage_members`.
