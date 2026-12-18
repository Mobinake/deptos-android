from typing import Annotated

from fastapi import APIRouter, Depends, Query, status

from app.api.deps import AuthContext, DbSession, require_permission
from app.core.rbac import Permission
from app.schemas.billing import (
    PaymentMethodCreateIn,
    PaymentMethodOut,
    PaymentMethodPatchIn,
    ReceiptSeriesCreateIn,
    ReceiptSeriesOut,
    ReceiptSeriesPatchIn,
)
from app.services import billing as billing_service

router = APIRouter(prefix="/realm", tags=["billing"])

BillingViewer = Annotated[AuthContext, Depends(require_permission(Permission.REALM_VIEW))]
BillingManager = Annotated[AuthContext, Depends(require_permission(Permission.REALM_MANAGE))]


@router.get("/receipt-series", response_model=list[ReceiptSeriesOut])
def list_receipt_series(context: BillingViewer, db: DbSession) -> list[ReceiptSeriesOut]:
    return billing_service.list_receipt_series(db, context.realm)


@router.post(
    "/receipt-series",
    response_model=ReceiptSeriesOut,
    status_code=status.HTTP_201_CREATED,
)
def create_receipt_series(
    payload: ReceiptSeriesCreateIn,
    context: BillingManager,
    db: DbSession,
) -> ReceiptSeriesOut:
    return billing_service.create_receipt_series(db, context.realm, payload)


@router.patch("/receipt-series/{series_id}", response_model=ReceiptSeriesOut)
def update_receipt_series(
    series_id: int,
    payload: ReceiptSeriesPatchIn,
    context: BillingManager,
    db: DbSession,
) -> ReceiptSeriesOut:
    return billing_service.update_receipt_series(db, context.realm, series_id, payload)


@router.delete("/receipt-series/{series_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_receipt_series(series_id: int, context: BillingManager, db: DbSession) -> None:
    billing_service.delete_receipt_series(db, context.realm, series_id)


@router.get("/payment-methods", response_model=list[PaymentMethodOut])
def list_payment_methods(
    context: BillingViewer,
    db: DbSession,
    include_inactive: Annotated[bool, Query()] = False,
) -> list[PaymentMethodOut]:
    return billing_service.list_payment_methods(
        db,
        context.realm,
        include_inactive=include_inactive,
    )


@router.post(
    "/payment-methods",
    response_model=PaymentMethodOut,
    status_code=status.HTTP_201_CREATED,
)
def create_payment_method(
    payload: PaymentMethodCreateIn,
    context: BillingManager,
    db: DbSession,
) -> PaymentMethodOut:
    return billing_service.create_payment_method(db, context.realm, payload)


@router.patch("/payment-methods/{method_id}", response_model=PaymentMethodOut)
def update_payment_method(
    method_id: int,
    payload: PaymentMethodPatchIn,
    context: BillingManager,
    db: DbSession,
) -> PaymentMethodOut:
    return billing_service.update_payment_method(db, context.realm, method_id, payload)


@router.delete("/payment-methods/{method_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_payment_method(method_id: int, context: BillingManager, db: DbSession) -> None:
    billing_service.delete_payment_method(db, context.realm, method_id)
