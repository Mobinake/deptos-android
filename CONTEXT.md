# CONTEXT.md — Vocabulario canónico de dominio (`deptos-android`)

Glosario canónico compartido entre el backend (`server/`) y el cliente Android (`app/`). Preserva la terminología y lógica de negocio de **Gestión de Edificios (`deptos` / MicroRealEstate)** y añade los términos propios de persistencia y sincronización móvil. Usar estos nombres exactos en módulos, tablas, DTOs, entidades Room y pantallas.

---

## 1. Módulos y entidades de dominio (heredados de `deptos`)

- **Organización (`Realm`)** — entidad que agrupa propiedades, contratos, inquilinos, alquileres y configuración del dueño.
  - Campos principales: `name`, `is_company`, datos societarios (`company_info`: razón social, RUC/NIF/SIRET, representante), `addresses` (`street1`, `street2`, `zip_code`, `city`, `state`, `country`), `contacts`, `bank_info`, `currency` (default `'PYG'`), `currency_symbol` (default `'₲'`), `locale` (default `'es'`), `timezone` (default `'America/Asuncion'`).
  - **Miembros**:
    - `owner` (`member1` en `deptos`): dueño de la organización, acceso total.
    - `collaborator` (`member2` en `deptos`): colaborador invitado por el dueño, acceso operativo sin gestión de acceso ni configuración de organización/SMTP.
  - **Configuración SMTP opcional** (`smtp_config`): `server`, `port`, `encryption` (`none`, `starttls`, `tls`), `user`, `password` (cifrado en servidor, nunca expuesto en texto plano), `from_email`, `reply_to_email`.

- **Usuario y Roles (`User`, `RealmRole`)** — cuentas autenticadas con email único case-insensitive y contraseña (Argon2):
  - `owner`: puede crear/editar organización, configurar SMTP, invitar o revocar colaborador y operar todos los módulos.
  - `collaborator`: accede a propiedades, contratos, inquilinos, alquileres, pagos, documentos, contabilidad y dashboard dentro de su organización; no gestiona miembros ni configuración de organización/SMTP.

- **Propiedad (`Property`)** — unidad inmobiliaria administrada dentro de un `Realm`.
  - **Ocho tipos (`PROPERTY_KINDS`)**: `apartment`, `building`, `room`, `office`, `store`, `garage`, `parking`, `letterbox`.
  - Campos clave: `name`, `type`, `description`, `surface`, `phone`, `digicode`, dirección (`street1`, `street2`, `zip_code`, `city`, `state`, `country`), `price` (monto base de referencia en `Decimal`), jerarquía opcional (`parent_id` FK a `Property` de tipo `building` y `floor` texto hasta 40 chars).
  - Estado de ocupación derivado (`occupied` / `vacant`): una propiedad está ocupada si algún inquilino activo la tiene asignada en la fecha actual.

- **Plantilla de Contrato (`Lease`)** — definición reutilizable de periodicidad y duración contractual.
  - Campos clave: `name`, `description`, `number_of_terms`, `time_range` (`hours`, `days`, `weeks`, `months`, `years`), `active`, `auto_renew`.

- **Inquilino (`Tenant`)** — contrato de arrendamiento concreto que vincula a un arrendatario con una `Lease` y una o más `Property`.
  - Datos personales / societarios: `name`, `is_company`, `company`, `manager`, `legal_form`, `tax_id` (equivalente a `siret`/`rcs`), `capital`, dirección, `contacts` (`TenantContact`: `name`, `email`, `phone1`, `phone2`).
  - Datos contractuales: `reference`, `lease_id`, `begin_date`, `end_date`, `termination_date`, `last_renewed_at`, `renewal_count`.
  - Propiedades asignadas (`TenantProperty`): `property_id`, `rent` (renta acordada), `expenses` (`title`, `amount`, `begin_date`, `end_date`), `entry_date`, `exit_date`.
  - Facturación e impuestos: `is_vat`, `vat_ratio` (porcentaje en escala `0–100`, ej. `"10.00"` para 10% de IVA), `discount` (descuento excepcional del contrato).
  - **Depósito en Garantía**: `expected_security_deposit`, movimientos de entrada (`security_deposit`: `amount`, `date`, `payment_type`, `reference`) y devoluciones (`security_deposit_refund`: mismas columnas).

- **Alquiler (`Rent`) y Pago (`RentPayment`)** — período de cobro identificado por `term` (`YYYYMMDDHH`, ej. `2026120100` para diciembre 2026 en contratos mensuales).
  - **Pipeline determinista de 7 pasos** (heredado de `services/api/src/businesslogic/tasks/1_base.ts..7_total.ts`, implementado en `Decimal` en el servidor):
    1. `base`: renta base (`pre_tax_amounts`) y gastos/expensas activas (`charges`) por propiedad vigente en el período.
    2. `debts`: cargos o deudas extra manuales del período (`debts`).
    3. `discounts`: descuento contractual + descuentos manuales (`discounts`).
    4. `vats`: IVA sobre base, expensas, deudas y negativo sobre descuentos (`vats`) según `vat_ratio / 100` (escala porcentual `0–100`).
    5. `balance`: saldo arrastrado del período inmediatamente anterior (`previous_rent.grand_total - previous_rent.payment`).
    6. `payments`: pagos registrados para ese `term` (`RentPayment`: `date`, `amount`, `payment_type`, `reference`).
    7. `total`: consolidación de `pre_tax_amount`, `charges`, `debts`, `discount`, `vat`, `balance`, `grand_total` y `payment`.
  - **Métodos de pago (`PAYMENT_METHODS`)**: `transfer`, `card`, `cash`, `cheque`, `direct_debit`, `other`.
  - **Estado derivado del período**: `paid`, `partially_paid`, `unpaid`, `not_due` (según `grand_total`, `payment` y fecha de vencimiento).

- **Plantilla de Documento (`Template`) y Documento (`Document`)** — gestión documental por organización, contrato e inquilino.
  - `Template`: tipo `text` (plantilla de texto/HTML con placeholders) o `file_descriptor` (requisito documental con `has_expiry_date`, `required`, `required_once_contract_terminated` y ejemplo adjunto).
  - `Document`: tipo `text` o `file` (`mime_type`, `expiry_date`, `url`/`storage_key`, `folder`, `deleted_at` soft-delete), vinculado a `template_id`, `tenant_id` y/o `lease_id`.
  - **Registro de correos (`EmailLog`)**: historial de avisos/recibos enviados por SMTP opcional (`template_name`, `record_id`, `term`, `sent_to`, `sent_at`, `status`).

- **Checklist de Configuración (`Todo`)** — tareas iniciales derivadas dinámicamente del estado del `Realm`: `setup_contract`, `setup_property`, `setup_tenant` (bloqueada hasta existir al menos 1 `Lease` y 1 `Property`) y `setup_email` (opcional cuando SMTP aún no está configurado).

---

## 2. Reglas de dominio no negociables

1. **Cálculo financiero en el dominio del servidor con `Decimal`**: los montos de alquileres, IVA, descuentos, gastos extra, saldos arrastrados y pagos se calculan exclusivamente en el backend usando `decimal.Decimal` (nunca `float` binario).
2. **Recálculo en cascada y consistencia online-only en finanzas**: registrar o editar un pago, agregar deudas/descuentos en un período o terminar un contrato recalcula en cascada los `term` posteriores dentro de una transacción PostgreSQL. Estas escrituras son **online-only** con `Idempotency-Key` para impedir divergencias de saldos entre dispositivos.
3. **Renovación preserva impuestos y descuentos**: al renovar un contrato (manual o automático), se conservan `vat_ratio` y `discount` del contrato vigente (regla heredada de `deptos` `#88`).
4. **Control de acceso estricto (`owner` vs `collaborator`)**: el backend valida cada permiso en cada endpoint; `collaborator` nunca puede modificar la organización, invitar/revocar colaboradores ni cambiar la configuración SMTP.
5. **Sin Puppeteer ni portal OTP de inquilinos**: la app Android está orientada a dueño y colaborador. Los recibos, avisos de renta y contratos se generan de forma nativa en Android con `PdfDocument` + `FileProvider` y se comparten por WhatsApp u otras apps, o se envían por correo vía SMTP opcional desde `server/`.

---

## 3. Términos propios de `deptos-android` (Offline-First y Sync)

- **SSOT local (`Room`)**: *Single Source of Truth* en el dispositivo. La UI Compose observa exclusivamente `Flow` de Room; la red actualiza Room y no alimenta pantallas directamente.
- **`SyncStatus`**: estado local de sincronización de cada registro mutable en Room:
  - `SYNCED`: coincide con la última versión confirmada por el servidor.
  - `PENDING_CREATE`: creado offline esperando `POST` en servidor.
  - `PENDING_UPDATE`: modificado offline esperando `PATCH` en servidor.
  - `FAILED_CONFLICT`: rechazado por el servidor (`409 Conflict` o `422`), requiere intervención del usuario.
- **`SyncQueue` / `PendingOperation`**: cola persistente en Room consumida por `WorkManager` cuando hay red (`NetworkType.CONNECTED`).
- **`local_id` vs `server_id`**: UUID generado en cliente para identificar borradores offline antes de recibir el ID definitivo del servidor (evita duplicados al reintentar).
- **`Idempotency-Key`**: cabecera HTTP con UUID por operación de escritura enviada desde la cola (o en operaciones financieras online-only) para que reintentos por red inestable no dupliquen registros ni pagos en PostgreSQL.
- **Delta Sync (`updated_since`)**: parámetro ISO-8601 UTC enviado al servidor para traer solo registros creados o modificados desde el último `last_sync_at` guardado en DataStore.
