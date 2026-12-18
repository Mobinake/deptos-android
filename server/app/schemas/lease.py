from pydantic import BaseModel, ConfigDict, Field, model_validator

from app.models.lease import LeaseTimeRange
from app.schemas.common import TimestampedOut
from app.schemas.safety import DuplicateWarningOut


class LeaseCreateIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str = Field(min_length=1, max_length=180)
    description: str | None = Field(default=None, max_length=2000)
    number_of_terms: int = Field(ge=1, le=1200)
    time_range: LeaseTimeRange
    active: bool = True
    auto_renew: bool = False


class LeasePatchIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str | None = Field(default=None, min_length=1, max_length=180)
    description: str | None = Field(default=None, max_length=2000)
    number_of_terms: int | None = Field(default=None, ge=1, le=1200)
    time_range: LeaseTimeRange | None = None
    active: bool | None = None
    auto_renew: bool | None = None

    @model_validator(mode="after")
    def _reject_null_required_fields(self) -> "LeasePatchIn":
        for field in ("name", "number_of_terms", "time_range", "active", "auto_renew"):
            if field in self.model_fields_set and getattr(self, field) is None:
                raise ValueError(f"{field} no puede ser nulo.")
        return self


class LeaseOut(TimestampedOut):
    id: int
    name: str
    description: str | None
    number_of_terms: int
    time_range: LeaseTimeRange
    active: bool
    auto_renew: bool
    duplicate_warning: DuplicateWarningOut | None = None
