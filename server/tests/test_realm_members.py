from sqlalchemy import create_engine, select
from sqlalchemy.orm import sessionmaker

from app.core.database import Base
from app.core.errors import NotFoundError
from app.core.security import hash_password
from app.models.realm import Realm
from app.models.user import User
from app.services.realm import deactivate_member
from tests.helpers import (
    bearer,
    create_owner_realm,
    login,
    random_email,
    random_password,
    signup_owner,
)


def _create_collaborator(client, owner_headers: dict[str, str]) -> dict:
    payload = {
        "email": random_email("collab"),
        "firstname": "Colaboradora",
        "lastname": "Original",
        "password": random_password(),
    }
    response = client.post("/api/v1/realm/members", headers=owner_headers, json=payload)
    assert response.status_code == 201, response.text
    session = login(client, email=payload["email"], password=payload["password"])
    return {**session, "id": response.json()["id"]}


def test_owner_edits_member_and_collaborator_is_forbidden(client, db_session) -> None:
    owner = signup_owner(client)
    owner_headers = bearer(owner["access_token"])
    collaborator = _create_collaborator(client, owner_headers)
    collab_headers = bearer(collaborator["access_token"])
    new_email = random_email("editado")
    keep_password = collaborator["password"]

    patched = client.patch(
        f"/api/v1/realm/members/{collaborator['id']}",
        headers=owner_headers,
        json={
            "firstname": "Ana",
            "lastname": "Editada",
            "email": f"  {new_email.upper()}  ",
        },
    )
    assert patched.status_code == 200, patched.text
    body = patched.json()
    assert body["id"] == collaborator["id"]
    assert body["firstname"] == "Ana"
    assert body["lastname"] == "Editada"
    assert body["email"] == new_email
    assert body["role"] == "collaborator"
    assert body["is_active"] is True

    assert (
        client.post(
            "/api/v1/auth/login",
            json={"email": collaborator["email"], "password": keep_password},
        ).status_code
        == 401
    )
    fresh = login(client, email=new_email, password=keep_password)
    assert client.get("/api/v1/auth/me", headers=bearer(fresh["access_token"])).status_code == 200

    alias_patch = client.patch(
        f"/api/v1/realm/members/{collaborator['id']}",
        headers=owner_headers,
        json={"name": "Nombre Alias", "last_name": "Apellido Alias"},
    )
    assert alias_patch.status_code == 200, alias_patch.text
    assert alias_patch.json()["firstname"] == "Nombre Alias"
    assert alias_patch.json()["lastname"] == "Apellido Alias"

    for method, path, payload in (
        ("patch", f"/api/v1/realm/members/{collaborator['id']}", {"firstname": "X"}),
        ("post", f"/api/v1/realm/members/{collaborator['id']}/activate", None),
        ("post", f"/api/v1/realm/members/{collaborator['id']}/deactivate", None),
        (
            "post",
            f"/api/v1/realm/members/{collaborator['id']}/password",
            {"password": random_password()},
        ),
    ):
        response = getattr(client, method)(
            path,
            headers=collab_headers,
            **({"json": payload} if payload is not None else {}),
        )
        assert response.status_code == 403, path
        assert response.json()["error"]["code"] == "PERMISSION_DENIED"

    empty = client.patch(
        f"/api/v1/realm/members/{collaborator['id']}",
        headers=owner_headers,
        json={},
    )
    assert empty.status_code == 422
    assert empty.json()["error"]["code"] == "VALIDATION_ERROR"

    null_name = client.patch(
        f"/api/v1/realm/members/{collaborator['id']}",
        headers=owner_headers,
        json={"firstname": None},
    )
    assert null_name.status_code == 422

    owner_email_conflict = client.patch(
        f"/api/v1/realm/members/{collaborator['id']}",
        headers=owner_headers,
        json={"email": owner["email"]},
    )
    assert owner_email_conflict.status_code == 409
    assert owner_email_conflict.json()["error"]["code"] == "EMAIL_IN_USE"

    other = create_owner_realm(client, db_session)
    other_conflict = client.patch(
        f"/api/v1/realm/members/{collaborator['id']}",
        headers=owner_headers,
        json={"email": other["email"]},
    )
    assert other_conflict.status_code == 409
    assert other_conflict.json()["error"]["code"] == "EMAIL_IN_USE"

    me = client.get("/api/v1/auth/me", headers=owner_headers).json()
    for target in (me["id"], 999999):
        assert (
            client.patch(
                f"/api/v1/realm/members/{target}",
                headers=owner_headers,
                json={"firstname": "Nadie"},
            ).status_code
            == 404
        )


def test_deactivate_reactivate_and_include_inactive(client) -> None:
    owner = signup_owner(client)
    owner_headers = bearer(owner["access_token"])
    collaborator = _create_collaborator(client, owner_headers)
    collab_headers = bearer(collaborator["access_token"])

    deactivated = client.post(
        f"/api/v1/realm/members/{collaborator['id']}/deactivate",
        headers=owner_headers,
    )
    assert deactivated.status_code == 200, deactivated.text
    assert deactivated.json()["is_active"] is False

    assert client.get("/api/v1/auth/me", headers=collab_headers).status_code == 401
    reused = client.get("/api/v1/realm/members", headers=collab_headers)
    assert reused.status_code == 401
    assert reused.json()["error"]["code"] == "INVALID_TOKEN"
    assert (
        client.post(
            "/api/v1/auth/refresh",
            json={"refresh_token": collaborator["refresh_token"]},
        ).status_code
        == 401
    )
    assert (
        client.post(
            "/api/v1/auth/login",
            json={"email": collaborator["email"], "password": collaborator["password"]},
        ).status_code
        == 401
    )

    default_list = client.get("/api/v1/realm/members", headers=owner_headers).json()
    assert [member["role"] for member in default_list] == ["owner"]

    with_inactive = client.get(
        "/api/v1/realm/members?include_inactive=true",
        headers=owner_headers,
    ).json()
    assert [member["role"] for member in with_inactive] == ["owner", "collaborator"]
    assert with_inactive[1]["is_active"] is False
    assert with_inactive[1]["firstname"] == "Colaboradora"

    again = client.post(
        f"/api/v1/realm/members/{collaborator['id']}/deactivate",
        headers=owner_headers,
    )
    assert again.status_code == 200
    assert again.json()["is_active"] is False

    reactivated = client.post(
        f"/api/v1/realm/members/{collaborator['id']}/activate",
        headers=owner_headers,
    )
    assert reactivated.status_code == 200, reactivated.text
    assert reactivated.json()["is_active"] is True

    # Los tokens previos a la desactivación siguen revocados.
    assert client.get("/api/v1/auth/me", headers=collab_headers).status_code == 401
    fresh = login(client, email=collaborator["email"], password=collaborator["password"])
    assert client.get("/api/v1/auth/me", headers=bearer(fresh["access_token"])).status_code == 200

    members = client.get("/api/v1/realm/members", headers=owner_headers).json()
    assert [member["role"] for member in members] == ["owner", "collaborator"]
    assert members[1]["is_active"] is True


def test_password_reset_revokes_sessions(client) -> None:
    owner = signup_owner(client)
    owner_headers = bearer(owner["access_token"])
    collaborator = _create_collaborator(client, owner_headers)
    collab_headers = bearer(collaborator["access_token"])
    new_password = random_password()

    short = client.post(
        f"/api/v1/realm/members/{collaborator['id']}/password",
        headers=owner_headers,
        json={"password": "corta"},
    )
    assert short.status_code == 422

    reset = client.post(
        f"/api/v1/realm/members/{collaborator['id']}/password",
        headers=owner_headers,
        json={"password": new_password},
    )
    assert reset.status_code == 204, reset.text

    assert client.get("/api/v1/auth/me", headers=collab_headers).status_code == 401
    assert (
        client.post(
            "/api/v1/auth/refresh",
            json={"refresh_token": collaborator["refresh_token"]},
        ).status_code
        == 401
    )
    assert (
        client.post(
            "/api/v1/auth/login",
            json={"email": collaborator["email"], "password": collaborator["password"]},
        ).status_code
        == 401
    )
    fresh = login(client, email=collaborator["email"], password=new_password)
    assert client.get("/api/v1/auth/me", headers=bearer(fresh["access_token"])).status_code == 200

    alias_password = random_password()
    alias_reset = client.post(
        f"/api/v1/realm/members/{collaborator['id']}/password",
        headers=owner_headers,
        json={"new_password": alias_password},
    )
    assert alias_reset.status_code == 204, alias_reset.text
    login(client, email=collaborator["email"], password=alias_password)


def test_member_lifecycle_rejects_stale_membership_across_sessions(tmp_path) -> None:
    db_path = tmp_path / "membership.db"
    engine = create_engine(
        f"sqlite:///{db_path}",
        connect_args={"check_same_thread": False, "timeout": 30},
    )
    Base.metadata.create_all(engine)
    factory = sessionmaker(bind=engine, autoflush=False, autocommit=False, expire_on_commit=False)

    with factory() as setup:
        owner = User(
            email=random_email("owner"),
            firstname="Dueño",
            lastname="Sesiones",
            hashed_password=hash_password(random_password()),
            is_active=True,
        )
        setup.add(owner)
        setup.flush()
        realm = Realm(name="Membresías", owner_id=owner.id)
        setup.add(realm)
        setup.flush()
        owner.realm_id = realm.id
        first = User(
            email=random_email("collab-a"),
            firstname="A",
            lastname="Original",
            hashed_password=hash_password(random_password()),
            is_active=True,
            realm_id=realm.id,
        )
        second = User(
            email=random_email("collab-b"),
            firstname="B",
            lastname="Reemplazo",
            hashed_password=hash_password(random_password()),
            is_active=True,
            realm_id=realm.id,
        )
        setup.add_all([first, second])
        setup.flush()
        realm.collaborator_id = first.id
        setup.commit()
        realm_id = realm.id
        first_id = first.id
        second_id = second.id

    with factory() as stale_session:
        stale_realm = stale_session.scalar(select(Realm).where(Realm.id == realm_id))
        assert stale_realm is not None
        assert stale_realm.collaborator_id == first_id
        stale_session.commit()

        with factory() as other_session:
            other_realm = other_session.get(Realm, realm_id)
            assert other_realm is not None
            other_realm.collaborator_id = second_id
            other_session.commit()

        try:
            deactivate_member(stale_session, stale_realm, first_id)
        except NotFoundError:
            pass
        else:
            raise AssertionError("Debe rechazar la membresía reemplazada.")
        stale_session.rollback()
        assert stale_realm.collaborator_id == second_id

    with factory() as check:
        stored_first = check.get(User, first_id)
        stored_second = check.get(User, second_id)
        stored_realm = check.get(Realm, realm_id)
        assert stored_first is not None and stored_first.is_active is True
        assert stored_second is not None and stored_second.is_active is True
        assert stored_realm is not None and stored_realm.collaborator_id == second_id
    engine.dispose()


def test_member_lifecycle_requires_auth_and_realm_isolation(client, db_session) -> None:
    owner = signup_owner(client)
    owner_headers = bearer(owner["access_token"])
    collaborator = _create_collaborator(client, owner_headers)
    other = create_owner_realm(client, db_session)
    other_headers = bearer(other["access_token"])
    base = f"/api/v1/realm/members/{collaborator['id']}"

    assert client.patch(base, json={"firstname": "Sin Token"}).status_code == 401
    assert client.post(f"{base}/deactivate").status_code == 401
    assert client.post(f"{base}/activate").status_code == 401
    assert client.post(f"{base}/password", json={"password": random_password()}).status_code == 401

    assert (
        client.patch(base, headers=other_headers, json={"firstname": "Ajeno"}).status_code == 404
    )
    assert client.post(f"{base}/deactivate", headers=other_headers).status_code == 404
    assert client.post(f"{base}/activate", headers=other_headers).status_code == 404
    assert (
        client.post(
            f"{base}/password",
            headers=other_headers,
            json={"password": random_password()},
        ).status_code
        == 404
    )
    assert (
        client.post(
            "/api/v1/realm/members/999999/deactivate",
            headers=owner_headers,
        ).status_code
        == 404
    )
    assert (
        client.post(
            "/api/v1/realm/members/999999/activate",
            headers=owner_headers,
        ).status_code
        == 404
    )
    assert (
        client.post(
            "/api/v1/realm/members/999999/password",
            headers=owner_headers,
            json={"password": random_password()},
        ).status_code
        == 404
    )
