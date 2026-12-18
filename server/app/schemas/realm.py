import re
from datetime import datetime
from typing import Literal
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from pydantic import AliasChoices, BaseModel, ConfigDict, Field, field_validator, model_validator

from app.schemas.validators import clean_email

_CURRENCY_PATTERN = re.compile(r"^[A-Z]{3}$")
_LOCALE_PATTERN = re.compile(r"^[a-z]{2,3}(?:[-_][A-Za-z]{2,8})?$")


class CompanyInfoIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    legal_name: str | None = Field(default=None, max_length=180)
    tax_id: str | None = Field(default=None, max_length=40)
    legal_structure: str | None = Field(default=None, max_length=80)
    capital: str | None = Field(default=None, max_length=40)
    representative: str | None = Field(default=None, max_length=180)
    manager: str | None = Field(default=None, max_length=180)


class AddressesIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    street1: str | None = Field(default=None, max_length=180)
    street2: str | None = Field(default=None, max_length=180)
    zip_code: str | None = Field(default=None, max_length=20)
    city: str | None = Field(default=None, max_length=120)
    state: str | None = Field(default=None, max_length=120)
    country: str | None = Field(default=None, max_length=120)


class ContactsIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str | None = Field(default=None, max_length=180)
    email: str | None = Field(default=None, max_length=254)
    phone1: str | None = Field(default=None, max_length=40)
    phone2: str | None = Field(default=None, max_length=40)

    @field_validator("email")
    @classmethod
    def _email(cls, value: str | None) -> str | None:
        return clean_email(value) if value else None


class BankInfoIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str | None = Field(default=None, max_length=180)
    account_name: str | None = Field(default=None, max_length=180)
    iban: str | None = Field(default=None, max_length=40)
    bic: str | None = Field(default=None, max_length=20)
    account_number: str | None = Field(default=None, max_length=40)
    branch: str | None = Field(default=None, max_length=120)


class SmtpConfigIn(BaseModel):
    model_config = ConfigDict(extra="forbid")

    server: str | None = Field(default=None, max_length=180)
    port: int | None = Field(default=None, ge=1, le=65535)
    encryption: Literal["none", "starttls", "tls", "ssl"] | None = None
    user: str | None = Field(default=None, max_length=180)
    password: str | None = Field(default=None, max_length=180)
    from_email: str | None = Field(default=None, max_length=254)
    reply_to_email: str | None = Field(default=None, max_length=254)

    @field_validator("server", "user", "from_email", "reply_to_email", mode="before")
    @classmethod
    def _strip_text(cls, value: object) -> object:
        if isinstance(value, str):
            return value.strip()
        return value


class SmtpConfigOut(BaseModel):
    server: str | None = None
    port: int | None = None
    encryption: str | None = None
    user: str | None = None
    from_email: str | None = None
    reply_to_email: str | None = None
    password_configured: bool = False


class RealmOut(BaseModel):
    id: int
    name: str
    is_company: bool
    owner_id: int
    collaborator_id: int | None
    currency: str
    currency_symbol: str
    locale: str
    timezone: str
    company_info: CompanyInfoIn | None = None
    addresses: AddressesIn | None = None
    contacts: ContactsIn | None = None
    bank_info: BankInfoIn | None = None
    smtp_config: SmtpConfigOut | None = None
    logo_url: str | None = None
    document_footer: str | None = None
    created_at: datetime
    updated_at: datetime


class RealmPatchIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    name: str | None = Field(default=None, min_length=1, max_length=180)
    is_company: bool | None = None
    currency: str | None = None
    currency_symbol: str | None = None
    locale: str | None = None
    timezone: str | None = None
    company_info: CompanyInfoIn | None = None
    addresses: AddressesIn | None = None
    contacts: ContactsIn | None = None
    bank_info: BankInfoIn | None = None
    smtp_config: SmtpConfigIn | None = None
    logo_url: str | None = Field(default=None, max_length=500)
    document_footer: str | None = Field(default=None, max_length=2000)

    @field_validator("logo_url", "document_footer")
    @classmethod
    def _blank_to_none(cls, value: str | None) -> str | None:
        if value is None:
            return None
        clean = value.strip()
        return clean or None

    @field_validator("currency")
    @classmethod
    def _currency(cls, value: str | None) -> str | None:
        if value is None:
            return None
        clean = value.strip().upper()
        if _CURRENCY_PATTERN.match(clean) is None:
            raise ValueError("currency debe ser un código ISO de 3 letras.")
        return clean

    @field_validator("currency_symbol")
    @classmethod
    def _currency_symbol(cls, value: str | None) -> str | None:
        if value is None:
            return None
        clean = value.strip()
        if not clean or len(clean) > 10:
            raise ValueError("currency_symbol no puede ser vacío.")
        return clean

    @field_validator("locale")
    @classmethod
    def _locale(cls, value: str | None) -> str | None:
        if value is None:
            return None
        clean = value.strip()
        if _LOCALE_PATTERN.match(clean) is None:
            raise ValueError("locale debe ser un código de idioma válido, por ejemplo 'es'.")
        return clean

    @field_validator("timezone")
    @classmethod
    def _timezone(cls, value: str | None) -> str | None:
        if value is None:
            return None
        clean = value.strip()
        try:
            ZoneInfo(clean)
        except (ZoneInfoNotFoundError, ValueError) as exc:
            raise ValueError(f"timezone desconocida: {clean}.") from exc
        return clean


class MemberOut(BaseModel):
    id: int
    email: str
    firstname: str
    lastname: str
    role: str
    is_active: bool = True


class MemberCreateIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    email: str
    firstname: str = Field(min_length=1, max_length=120)
    lastname: str = Field(min_length=1, max_length=120)
    password: str = Field(min_length=8, max_length=128)

    @field_validator("email")
    @classmethod
    def _email(cls, value: str) -> str:
        return clean_email(value)


class MemberPatchIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, populate_by_name=True, extra="forbid")

    firstname: str | None = Field(
        default=None,
        min_length=1,
        max_length=120,
        validation_alias=AliasChoices("firstname", "name"),
    )
    lastname: str | None = Field(
        default=None,
        min_length=1,
        max_length=120,
        validation_alias=AliasChoices("lastname", "last_name"),
    )
    email: str | None = Field(default=None, max_length=254)

    @field_validator("email")
    @classmethod
    def _email(cls, value: str | None) -> str | None:
        return clean_email(value) if value is not None else None

    @model_validator(mode="after")
    def _require_any_field(self) -> "MemberPatchIn":
        if not self.model_fields_set:
            raise ValueError("Debe indicar al menos un campo para actualizar.")
        for field in ("firstname", "lastname", "email"):
            if field in self.model_fields_set and getattr(self, field) is None:
                raise ValueError(f"{field} no puede ser nulo.")
        return self


class MemberPasswordIn(BaseModel):
    model_config = ConfigDict(populate_by_name=True, extra="forbid")

    password: str = Field(
        min_length=8,
        max_length=128,
        validation_alias=AliasChoices("password", "new_password"),
    )
