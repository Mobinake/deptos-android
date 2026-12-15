from collections.abc import Generator

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.orm import Session, sessionmaker
from sqlalchemy.pool import StaticPool

from app.core.database import Base, enable_sqlite_foreign_keys, get_db
from app.main import create_app


@pytest.fixture
def db_session() -> Generator[Session, None, None]:
    engine = create_engine(
        "sqlite://",
        connect_args={"check_same_thread": False},
        poolclass=StaticPool,
    )
    enable_sqlite_foreign_keys(engine)
    Base.metadata.create_all(bind=engine)
    testing_session = sessionmaker(bind=engine, autoflush=False, autocommit=False)
    db = testing_session()
    try:
        yield db
    finally:
        db.close()
        Base.metadata.drop_all(bind=engine)


@pytest.fixture
def client(db_session: Session) -> Generator[TestClient, None, None]:
    app = create_app()

    def _override_get_db() -> Generator[Session, None, None]:
        yield db_session

    app.dependency_overrides[get_db] = _override_get_db
    with TestClient(app) as test_client:
        yield test_client
    app.dependency_overrides.clear()


@pytest.fixture
def client_factory(db_session: Session):
    clients: list[TestClient] = []

    def _factory(ip_address: str = "testclient") -> TestClient:
        app = create_app()

        def _override_get_db() -> Generator[Session, None, None]:
            yield db_session

        app.dependency_overrides[get_db] = _override_get_db
        test_client = TestClient(app, client=(ip_address, 50000))
        test_client.__enter__()
        clients.append(test_client)
        return test_client

    try:
        yield _factory
    finally:
        for test_client in clients:
            test_client.__exit__(None, None, None)
