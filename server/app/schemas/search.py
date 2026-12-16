from pydantic import BaseModel

from app.schemas.lease import LeaseOut
from app.schemas.property import PropertyOut
from app.schemas.tenant import TenantOut


class SearchOut(BaseModel):
    q: str
    properties: list[PropertyOut]
    leases: list[LeaseOut]
    tenants: list[TenantOut]
