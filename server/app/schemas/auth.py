from pydantic import BaseModel, ConfigDict, Field, field_validator

from app.schemas.validators import clean_email


class SignupStatusOut(BaseModel):
    open: bool


class SignupIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    email: str
    password: str = Field(min_length=8, max_length=128)
    firstname: str = Field(min_length=1, max_length=120)
    lastname: str = Field(min_length=1, max_length=120)
    name: str | None = Field(default=None, max_length=180)

    @field_validator("email")
    @classmethod
    def _email(cls, value: str) -> str:
        return clean_email(value)


class LoginIn(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")

    email: str
    password: str = Field(min_length=1, max_length=128)


class RefreshIn(BaseModel):
    model_config = ConfigDict(extra="forbid")

    refresh_token: str = Field(min_length=1)


class LogoutIn(BaseModel):
    model_config = ConfigDict(extra="forbid")

    refresh_token: str = Field(min_length=1)


class ChangePasswordIn(BaseModel):
    model_config = ConfigDict(extra="forbid")

    current_password: str = Field(min_length=1, max_length=128)
    new_password: str = Field(min_length=8, max_length=128)


class UserProfileOut(BaseModel):
    id: int
    email: str
    firstname: str
    lastname: str
    realm_id: int
    role: str
    permissions: list[str]


class TokenResponse(BaseModel):
    access_token: str
    refresh_token: str
    expires_in: int
    user: UserProfileOut
