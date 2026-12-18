from pydantic import BaseModel


class DuplicateMatchOut(BaseModel):
    id: int
    name: str
    tax_id: str | None = None


class DuplicateWarningOut(BaseModel):
    fields: list[str]
    matches: list[DuplicateMatchOut]
    message: str


class DeleteCheckOut(BaseModel):
    resource: str
    id: int
    name: str | None = None
    blocked: bool
    reason: str | None = None
    counts: dict[str, int]
