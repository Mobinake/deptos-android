import re

_EMAIL_PATTERN = re.compile(r"^[^@\s]+@[^@\s]+\.[^@\s]+$")


def clean_email(value: str) -> str:
    clean = (value or "").strip().lower()
    if len(clean) > 254 or _EMAIL_PATTERN.match(clean) is None:
        raise ValueError("El email no es válido.")
    return clean
