from fastapi import APIRouter

from app.api.v1 import auth, leases, meta, properties, realm, todos

api_v1_router = APIRouter(prefix="/api/v1")
api_v1_router.include_router(meta.router)
api_v1_router.include_router(auth.router)
api_v1_router.include_router(realm.router)
api_v1_router.include_router(properties.router)
api_v1_router.include_router(leases.router)
api_v1_router.include_router(todos.router)
