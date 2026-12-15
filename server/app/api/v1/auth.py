from fastapi import APIRouter, Request, status

from app.api.deps import CurrentAuth, DbSession
from app.schemas.auth import (
    ChangePasswordIn,
    LoginIn,
    LogoutIn,
    RefreshIn,
    SignupIn,
    SignupStatusOut,
    TokenResponse,
    UserProfileOut,
)
from app.services import auth as auth_service

router = APIRouter(prefix="/auth", tags=["auth"])


def _token_response(session: auth_service.AuthSession) -> TokenResponse:
    return TokenResponse(
        access_token=session.tokens.access_token,
        refresh_token=session.tokens.refresh_token,
        expires_in=session.tokens.expires_in,
        user=auth_service.build_profile(session.user, session.realm, session.role),
    )


def _client_ip(request: Request) -> str:
    if request.client is None or not request.client.host:
        return "unknown"
    return request.client.host


@router.get("/signup/status", response_model=SignupStatusOut)
def signup_status(db: DbSession) -> SignupStatusOut:
    return SignupStatusOut(open=auth_service.signup_open(db))


@router.post("/signup", response_model=TokenResponse, status_code=status.HTTP_201_CREATED)
def signup(payload: SignupIn, db: DbSession) -> TokenResponse:
    return _token_response(auth_service.signup(db, payload))


@router.post("/login", response_model=TokenResponse)
def login(payload: LoginIn, request: Request, db: DbSession) -> TokenResponse:
    session = auth_service.login(
        db,
        email=payload.email,
        password=payload.password,
        ip_address=_client_ip(request),
    )
    return _token_response(session)


@router.post("/refresh", response_model=TokenResponse)
def refresh(payload: RefreshIn, db: DbSession) -> TokenResponse:
    return _token_response(auth_service.refresh(db, payload.refresh_token))


@router.post("/logout", status_code=status.HTTP_204_NO_CONTENT)
def logout(payload: LogoutIn, context: CurrentAuth, db: DbSession) -> None:
    auth_service.logout(db, context.user, payload.refresh_token)


@router.post("/change-password", status_code=status.HTTP_204_NO_CONTENT)
def change_password(payload: ChangePasswordIn, context: CurrentAuth, db: DbSession) -> None:
    auth_service.change_password(
        db,
        context.user,
        current_password=payload.current_password,
        new_password=payload.new_password,
    )


@router.get("/me", response_model=UserProfileOut)
def me(context: CurrentAuth) -> UserProfileOut:
    return auth_service.build_profile(context.user, context.realm, context.role)
