from pydantic import BaseModel


class HealthOut(BaseModel):
    status: str
    database: str


class ApiInfoOut(BaseModel):
    service: str
    version: str
    environment: str
    timezone: str
    currency: str
    currency_symbol: str
    locale: str
    modules: dict[str, str]
