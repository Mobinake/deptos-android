from fastapi import APIRouter

from app.api.deps import CurrentAuth, DbSession
from app.schemas.sync import SyncPullIn, SyncPullOut, SyncPushIn, SyncPushOut
from app.services import sync as sync_service

router = APIRouter(prefix="/sync", tags=["sync"])


@router.post("/pull", response_model=SyncPullOut)
def pull_sync(payload: SyncPullIn, context: CurrentAuth, db: DbSession) -> SyncPullOut:
    return sync_service.pull_sync(db, context.realm, payload.since)


@router.post("/push", response_model=SyncPushOut)
def push_sync(payload: SyncPushIn, context: CurrentAuth, db: DbSession) -> SyncPushOut:
    return sync_service.push_sync(db, context.realm, payload)
