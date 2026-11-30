"""Integration test fixtures: in-memory async SQLite + FakeRedis + httpx AsyncClient."""

from collections.abc import AsyncIterator
from pathlib import Path

import pytest
from fakeredis.aioredis import FakeRedis
from httpx import ASGITransport, AsyncClient
from sqlalchemy import event
from sqlalchemy.engine import Connection
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine
from sqlalchemy.pool import NullPool

from gateway.app.core.config import GatewaySettings
from gateway.app.db.models import Base
from gateway.app.main import create_app
from tests.factories import (
    FakeGooglePlayVerifier,
    FakeGoogleTokenVerifier,
    FakePubSubOidcVerifier,
)


@pytest.fixture
def test_settings() -> GatewaySettings:
    return GatewaySettings(
        app_env="development",
        auth_mode="cloud",
        database_url="sqlite+aiosqlite:///:memory:",
        jwt_secret_key="test-secret-key-with-sufficient-length-for-hs256-signing-0123456789",
        jwt_access_ttl_seconds=900,
        jwt_refresh_ttl_seconds=2_592_000,
        google_oauth_client_id="test-client-id.apps.googleusercontent.com",
    )


@pytest.fixture
async def db_session_factory(tmp_path: Path) -> AsyncIterator[async_sessionmaker[AsyncSession]]:
    db_file = tmp_path / "gateway_test.sqlite3"
    engine = create_async_engine(
        f"sqlite+aiosqlite:///{db_file.as_posix()}",
        connect_args={"check_same_thread": False},
        poolclass=NullPool,
        future=True,
    )

    @event.listens_for(engine.sync_engine, "connect")
    def _enable_sqlite_fks(dbapi_connection: Connection, _connection_record: object) -> None:
        cursor = dbapi_connection.cursor()  # type: ignore[attr-defined]
        cursor.execute("PRAGMA foreign_keys=ON")
        cursor.close()

    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)

    factory = async_sessionmaker(bind=engine, class_=AsyncSession, expire_on_commit=False)
    try:
        yield factory
    finally:
        await engine.dispose()


@pytest.fixture
async def fake_redis() -> AsyncIterator[FakeRedis]:
    client = FakeRedis(decode_responses=False)
    try:
        yield client
    finally:
        await client.aclose()


@pytest.fixture
def fake_play_verifier() -> FakeGooglePlayVerifier:
    return FakeGooglePlayVerifier()


@pytest.fixture
async def client(
    test_settings: GatewaySettings,
    db_session_factory: async_sessionmaker[AsyncSession],
    fake_redis: FakeRedis,
    fake_play_verifier: FakeGooglePlayVerifier,
) -> AsyncIterator[AsyncClient]:
    app = create_app(
        settings=test_settings,
        session_factory=db_session_factory,
        redis_client=fake_redis,
        google_verifier=FakeGoogleTokenVerifier(),
        play_verifier=fake_play_verifier,
        pubsub_verifier=FakePubSubOidcVerifier(),
    )
    transport = ASGITransport(app=app)
    async with AsyncClient(transport=transport, base_url="http://testserver") as async_client:
        yield async_client
