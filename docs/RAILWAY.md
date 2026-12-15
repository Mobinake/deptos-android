# Despliegue en Railway — `deptos-android-api`

Infraestructura backend en Railway para el port Android de **Deptos**, **totalmente independiente** del proyecto web `deptos` y de `medvet-android-api`.

---

## 1. Proyecto y servicios

| Recurso | Valor | Notas |
| :--- | :--- | :--- |
| **Proyecto Railway** | `deptos-android-api` (`c301c52a-b5df-4ff1-9091-b0ab94723798`) | Workspace `Mobin Enrique Akhtar Khavari's Projects` |
| **Ambiente activo** | `production` (`39da9987-9023-4fbc-b3c5-e822924e1f1f`) | — |
| **Servicio API** | `api` (`6a60e9bb-439b-4593-8101-bf932ab8cae9`) | FastAPI + Uvicorn + Alembic construido desde `server/Dockerfile` |
| **Base de datos** | `Postgres` (`b4c4c8ae-e67a-4faa-a60c-b8cd7b868f6d`) | PostgreSQL gestionado |
| **URL pública HTTPS** | `https://api-production-093469f0.up.railway.app` | Dominio generado por Railway |

### Endpoints verificados en vivo
- `GET https://api-production-093469f0.up.railway.app/health` → `200 OK` (`{"status":"ok","database":"ok"}`)
- `GET https://api-production-093469f0.up.railway.app/api/v1/info` → `200 OK` (metadatos, `America/Asuncion`, `PYG`, `₲`, `es`)
- `GET https://api-production-093469f0.up.railway.app/docs` → `200 OK` (Swagger / OpenAPI)

---

## 2. Variables de entorno configuradas

Ningún valor secreto se guarda en Git. En el servicio `api` de Railway están configuradas:

| Variable | Propósito |
| :--- | :--- |
| `DATABASE_URL` | Referencia interna `${{Postgres.DATABASE_URL}}` hacia el servicio `Postgres` |
| `SECRET_KEY` | Clave criptográfica (>=32 caracteres) para firma JWT HS256 |
| `ENVIRONMENT` | `production` (exige `SECRET_KEY` segura al arrancar) |
| `TIMEZONE` | `America/Asuncion` |
| `CURRENCY` | `PYG` |
| `CURRENCY_SYMBOL` | `₲` |
| `LOCALE` | `es` |
| `DEPTOS_ADMIN_EMAIL` *(opcional)* | Si se define junto a `DEPTOS_ADMIN_PASSWORD`, crea el dueño y organización inicial al arrancar |
| `DEPTOS_ADMIN_PASSWORD` *(opcional)* | Contraseña del dueño inicial (usar en caso de no usar `/api/v1/auth/signup`) |
| `DEPTOS_ADMIN_FIRSTNAME` *(opcional)* | Nombre del dueño inicial |
| `DEPTOS_ADMIN_LASTNAME` *(opcional)* | Apellido del dueño inicial |

---

## 3. Comandos operativos (desde `server/`)

```bash
# Estado del proyecto y servicios
railway status
railway service list

# Desplegar cambios locales de server/ al servicio api
railway up --service api --detach --message "chore(server): deploy"

# Ver logs de runtime / build
railway logs --service api --lines 80
railway deployment list --service api

# Verificar dominio
railway domain list --service api
```

---

## 4. Conectar autodeploy desde GitHub (post-merge a `main`)

El despliegue inicial del bosquejo se subió por CLI (`railway up`). Una vez mergeado el PR `dev -> main` en GitHub:

1. En Railway (`deptos-android-api` → servicio `api` → **Settings → Source**):
   - Conectar el repositorio `Mobinake/deptos-android`, rama `main`.
   - Configurar **Root Directory** = `/server`.
2. Alternativamente por CLI (con `Root Directory: /server` configurado en el servicio):
   ```bash
   railway service source connect --repo Mobinake/deptos-android --branch main --service api
   ```
3. Cada merge hacia `main` reconstruirá `server/Dockerfile`, ejecutará `alembic upgrade head` vía `entrypoint.sh` y levantará Uvicorn sobre `0.0.0.0:$PORT`.
