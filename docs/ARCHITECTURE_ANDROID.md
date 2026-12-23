# Arquitectura Android — `deptos-android`

Este documento define las decisiones técnicas, capas, convenciones y políticas offline-first del cliente nativo Android (`app/`, iniciado en Fase 1). Refleja la arquitectura implementada del cliente nativo Android (`app/`).

---

## 1. Stack técnico congelado (MAD — Modern Android Development)

| Área | Elección estándar | Notas |
| :--- | :--- | :--- |
| **Lenguaje** | Kotlin 2.2.x | Null-safety estricto, Coroutines, `Flow` / `StateFlow`, `kotlinx.serialization` |
| **Build** | Gradle Kotlin DSL + Version Catalog (`gradle/libs.versions.toml`) | `compileSdk` / `targetSdk` `37`, `minSdk` `26` (Android 8.0+) |
| **UI** | Jetpack Compose + Material 3 (Compose BOM `2026.02.01`+) | Single-Activity, `enableEdgeToEdge()`, manejo explícito de `WindowInsets` (`statusBars`, `navigationBars`, `ime`) |
| **Navegación** | Navigation Compose type-safe (`@Serializable`) | Sin rutas string mágicas; gestión explícita de *back stack* |
| **Estado / UDF** | `ViewModel` + `StateFlow<UiState>` + `collectAsStateWithLifecycle()` | `SavedStateHandle` para sobrevivir a rotación y *Process Death* |
| **DI** | Hilt + **KSP** | Prohibido `kapt` (legado y lento) |
| **BD local** | Room (SQLite) + **KSP** | Migraciones explícitas versionadas + exportación de esquemas JSON |
| **Preferencias** | Preferences DataStore | URL del servidor en builds `debug`, último filtro elegido (año/mes), `last_sync_at` |
| **Red** | Retrofit 3 + OkHttp 5 + `kotlinx.serialization` | Interceptor `Authorization: Bearer`, `Authenticator` para refresh token, `HttpLoggingInterceptor` solo en `BuildConfig.DEBUG` |
| **Background** | WorkManager (`HiltWorker`) | Cola de sincronización (`NetworkType.CONNECTED`, backoff exponencial) y recordatorios locales |
| **Imágenes y archivos** | Coil (`coil-compose`) + Android Photo/Document Picker | Copiar archivos seleccionados a `context.filesDir` antes de guardar ruta en Room |
| **Seguridad** | Android Keystore (AES-GCM) + `network_security_config.xml` | Cifrado de `access_token` y `refresh_token`; HTTP claro solo en `src/debug`, HTTPS estricto en `src/release` |
| **Testing** | JUnit4, `kotlinx-coroutines-test`, Turbine, OkHttp `MockWebServer`, Compose UI Test, Robolectric | Fakes en memoria para `Repository`/`DAO` en tests de `ViewModel` |

---

## 2. Arquitectura en capas y Flujo Unidireccional de Datos (UDF)

Se adopta la *Guide to App Architecture* oficial:

```text
┌──────────────────────────────────────────────────────────┐
│ UI Layer (Compose + ViewModel)                           │
│  - Composables stateless reciben UiState y emiten eventos│
│  - ViewModel expone StateFlow<UiState> + eventos one-off │
│  - SavedStateHandle preserva filtros/borradores          │
└───────────────────────────┬──────────────────────────────┘
                            │ observa Flow / invoca acciones
┌───────────────────────────▼──────────────────────────────┐
│ Domain Layer (opcional, solo casos complejos)            │
│  - UseCases cuando hay reglas transversales:             │
│    ej. cálculo de preview de depósito/liquidación,       │
│    orquestación de sincronización                        │
└───────────────────────────┬──────────────────────────────┘
                            │
┌───────────────────────────▼──────────────────────────────┐
│ Data Layer (Repositories + DataSources)                  │
│  - Repository = frontera única de datos                  │
│  - LocalDataSource: Room DAOs (SSOT) + DataStore         │
│  - RemoteDataSource: Retrofit API + AuthTokenProvider    │
│  - SyncCoordinator / WorkManager                         │
└──────────────────────────────────────────────────────────┘
```

### Reglas estrictas de capa
1. Un `@Composable` de pantalla **nunca** habla con Retrofit ni con Room directamente; tampoco se pasan instancias de `ViewModel` a sub-composables reutilizables (*State Hoisting*).
2. Toda pantalla observa estado con `collectAsStateWithLifecycle()`.
3. Las pantallas CRUD simples pueden hablar `ViewModel -> Repository` sin *UseCase* de relleno (evitar sobre-ingeniería).
4. Los DTOs de red (`@Serializable`), entidades de Room (`@Entity`) y modelos de dominio/UI viven separados con mappers explícitos. Los montos monetarios se manejan como `BigDecimal` o `String` decimal exacto en límites de red/Room, nunca como `Double` para cálculos financieros.

---

## 3. Estructura de paquetes actual (`com.deptos.android`)

```text
app/src/main/java/com/deptos/android/
├── DeptosApp.kt                     # @HiltAndroidApp + Configuration.Provider (WorkManager)
├── MainActivity.kt                  # Single-Activity Edge-to-Edge + NavHost raíz
├── core/
│   ├── datastore/                   # Preferences DataStore (año/mes seleccionado, lastSyncAt, baseUrl debug)
│   ├── export/                      # Exportación de reportes CSV y soporte de archivos
│   ├── files/                       # Copia y gestión segura de adjuntos en filesDir
│   ├── i18n/                        # Localización reactiva (Español / Portugués)
│   ├── network/                     # Retrofit, AuthInterceptor, TokenAuthenticator, NetworkResult
│   ├── notifications/               # Alertas y recordatorios locales (POST_NOTIFICATIONS)
│   ├── pdf/                         # PdfGenerator (android.graphics.pdf.PdfDocument)
│   ├── security/                    # KeystoreCryptoManager + EncryptedSessionStore
│   ├── session/                     # Estado de sesión y ciclo de vida de autenticación
│   ├── share/                       # FileProviderHelper e intents (WhatsApp wa.me)
│   └── sync/                        # SyncWorker, SyncScheduler, ConflictResolver
├── data/
│   ├── local/                       # DeptosDatabase, Entities, DAOs, Migrations
│   ├── remote/                      # ApiService interfaces y dto/ (@Serializable)
│   └── repository/                  # Implementaciones Repository (Auth, Realm, Property, Lease, Tenant, Rent, Document, Dashboard)
├── di/                              # Módulos de inyección Hilt
├── domain/
│   ├── model/                       # Modelos puros de dominio y enums (RealmRole, PropertyKind, PaymentMethod, RentStatus...)
│   ├── navigation/                  # Contratos y utilidades de navegación
│   └── repository/                  # Interfaces de Repository (para tests con fakes)
├── feature/
│   ├── access/                      # Gestión de colaboradores y control de acceso
│   ├── activity/                    # Actividad anual y exportación CSV
│   ├── auth/                        # LoginScreen, SignupScreen, OnboardingRealmScreen
│   ├── billing/                     # Series de recibos y métodos de pago
│   ├── dashboard/                   # Resumen ocupación/cobranzas del mes, checklist inicial, badge sync
│   ├── documents/                   # Documentos y adjuntos de inquilino
│   ├── emails/                      # Envío e historial de correos SMTP
│   ├── help/                        # Pantalla de ayuda y guía rápida
│   ├── leases/                      # Plantillas de contratos (periodicidad, términos, auto_renew)
│   ├── organization/                # Datos de organización, identidad visual y banco
│   ├── properties/                  # Listado, búsqueda, filtros, jerarquía y alta/edición de propiedades
│   ├── reminders/                   # Centro de Recordatorios WhatsApp
│   ├── rents/                       # Alquileres por mes/año: RentsScreen.kt, RentsListContent.kt, RentDetailContent.kt, RentDialogs.kt, RentsViewModel.kt
│   ├── search/                      # Buscador global (Room + API)
│   ├── settings/                    # Perfil, idioma, tema, SMTP opcional, URL debug, logout
│   ├── shell/                       # MainShell.kt, Gate.kt, Routes.kt
│   ├── templates/                   # Plantillas documentales
│   └── tenants/                     # Inquilinos: TenantsScreen.kt, TenantListContent.kt, TenantDetailContent.kt, TenantDetailActions.kt, TenantDialogs.kt, TenantForm.kt, TenantFormScreen.kt, TenantUiHelpers.kt, TenantsViewModel.kt
└── ui/
    └── theme/                       # Theme.kt, DesignSystemPreviews.kt (Design System Material 3)
```

---

## 4. Estrategia Offline-First y manejo de conflictos

No todas las operaciones inmobiliarias tienen el mismo riesgo de concurrencia sin conexión:

| Operación | Comportamiento Offline | Estrategia de Sincronización |
| :--- | :--- | :--- |
| **Lectura** (organización, propiedades, plantillas de contrato, inquilinos, alquileres cacheados, documentos locales) | **100% disponible** desde Room (SSOT). | *Pull-to-refresh* + delta sync periódico (`POST /api/v1/sync/pull` + `updated_since` en listados) vía `WorkManager`. |
| **Alta / edición de Propiedad o Plantilla de Contrato (`Lease`)** | Permitido offline (`PENDING_CREATE` / `PENDING_UPDATE`). | Cola `SyncWorker` con `Idempotency-Key`. Si hay conflicto de nombre o eliminación con inquilino activo (`409`), pasa a `FAILED_CONFLICT` para corrección. |
| **Alta / edición de Inquilino, Contactos o Asignación de Propiedades** | Permitido offline sobre propiedad/contrato ya sincronizado o creado en la misma cola ordenada. | Cola FIFO respetando orden padre → hijo (`Property`/`Lease` → `Tenant`). Si hay solapamiento de propiedad ocupada (`409`), pasa a `FAILED_CONFLICT`. |
| **Registro / edición de Pagos, Deudas/Descuentos de Alquiler y Terminación/Liquidación de Contrato** | **Requiere conexión (Online-Only)**. | El recálculo en cascada de saldos arrastrados, IVA y liquidación final ocurre atómicamente en PostgreSQL dentro de transacción con `Idempotency-Key`. |
| **Envío de correo SMTP** | **Requiere conexión (Online-Only)**. | El servidor despacha el correo vía SMTP configurado en el `Realm` y registra `EmailLog`. |
| **Generación y compartición de PDF (Aviso, Recibo, Contrato)** | **100% disponible offline** sobre datos cacheados en Room. | Renderizado local en Android con `android.graphics.pdf.PdfDocument` → `filesDir/pdfs/` → `FileProvider`. |

---

## 5. Capacidades nativas Android

1. **PDF nativo y compartición (`PdfDocument` + `FileProvider`)**:
   - Generación local de **Aviso de Renta**, **Recibo de Pago** y **Resumen/Contrato** usando `android.graphics.pdf.PdfDocument`, con logo/datos bancarios de la organización y moneda configurada (`₲` por defecto).
   - Archivo guardado en `context.filesDir/pdfs/` y compartido mediante `FileProvider` (`content://` + `FLAG_GRANT_READ_URI_PERMISSION`, nunca `file://`).
2. **WhatsApp para avisos de cobro, recibos y recordatorios**:
   - `Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$phone?text=$encodedText"))` prellenado con saludo, período y saldo pendiente o monto abonado.
   - Manejo seguro de `ActivityNotFoundException` mostrando `Snackbar` si no hay app compatible.
3. **Adjuntos documentales (contratos firmados, DNI/RUC, comprobantes)**:
   - Selección mediante `ActivityResultContracts.PickVisualMedia` y `ActivityResultContracts.OpenDocument` (sin pedir permisos amplios de almacenamiento).
   - Copia inmediata a `context.filesDir/documents/` antes de persistir o subir por multipart.
4. **Exportación CSV**:
   - Descarga de reportes contables/CSV generados por el servidor (con protección contra CSV injection) guardados en `filesDir/exports/` y compartidos vía `FileProvider`.
5. **Notificaciones locales**:
   - Alertas de contratos próximos a vencer (`contracts/near-renewal`), alquileres vencidos impagos y conflictos de sincronización vía `WorkManager`.
   - Solicitud en runtime de `POST_NOTIFICATIONS` en Android 13+ (API 33+) con degradación elegante si el usuario la rechaza.

---

## 6. Seguridad móvil y variantes de compilación

- **Tokens JWT**: el par `access_token` + `refresh_token` se cifra con **Android Keystore** (`AES/GCM/NoPadding`, clave no exportable) antes de persistirse en DataStore. Nunca se guarda en texto plano ni en Room.
- **Autenticación transparente**:
  - `AuthInterceptor` inyecta `Authorization: Bearer <access_token>`.
  - `TokenAuthenticator` captura `401`, refresca una sola vez con `Mutex` usando `/api/v1/auth/refresh`; si falla (`401`), limpia la sesión local y redirige a `Login`.
- **Seguridad de red (`network_security_config.xml`)**:
  - `src/debug/res/xml/network_security_config.xml`: permite HTTP claro **exclusivamente** para `10.0.2.2`, `localhost` y LAN de desarrollo.
  - `src/release/res/xml/network_security_config.xml`: **HTTPS estricto** (`cleartextTrafficPermitted="false"`), apuntando al dominio Railway HTTPS.
- **Build Variants**:
  - `debug`: `applicationIdSuffix ".debug"`, URL editable en **Ajustes**, logging HTTP `BODY`.
  - `release`: `isMinifyEnabled = true`, `isShrinkResources = true` (**R8**), reglas `proguard-rules.pro` para `@Serializable` y Retrofit, `signingConfig` desde `keystore.properties` (ignorado en `.gitignore`).
