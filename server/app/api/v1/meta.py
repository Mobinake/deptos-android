from fastapi import APIRouter

from app.core.config import get_settings
from app.schemas.health import ApiInfoOut

router = APIRouter(tags=["meta"])


@router.get("/info", response_model=ApiInfoOut)
def api_info() -> ApiInfoOut:
    settings = get_settings()
    return ApiInfoOut(
        service=settings.app_name,
        version=settings.app_version,
        environment=settings.environment,
        timezone=settings.timezone,
        currency=settings.currency,
        currency_symbol=settings.currency_symbol,
        locale=settings.locale,
        modules={
            "health": "ready",
            "auth": "planned",
            "realms": "planned",
            "properties": "planned",
            "leases": "planned",
            "tenants": "planned",
            "rents": "planned",
            "dashboard": "planned",
            "documents": "planned",
        },
    )
