from fastapi import APIRouter

from app.api.v1 import (
    accounting,
    auth,
    billing,
    csv,
    dashboard,
    documents,
    emails,
    leases,
    meta,
    properties,
    realm,
    reminders,
    rents,
    search,
    sync,
    templates,
    tenants,
    todos,
)

api_v1_router = APIRouter(prefix="/api/v1")
api_v1_router.include_router(meta.router)
api_v1_router.include_router(auth.router)
api_v1_router.include_router(realm.router)
api_v1_router.include_router(billing.router)
api_v1_router.include_router(properties.router)
api_v1_router.include_router(leases.router)
api_v1_router.include_router(tenants.router)
api_v1_router.include_router(rents.router)
api_v1_router.include_router(reminders.router)
api_v1_router.include_router(search.router)
api_v1_router.include_router(dashboard.router)
api_v1_router.include_router(accounting.router)
api_v1_router.include_router(csv.router)
api_v1_router.include_router(sync.router)
api_v1_router.include_router(templates.router)
api_v1_router.include_router(documents.router)
api_v1_router.include_router(emails.router)
api_v1_router.include_router(todos.router)
