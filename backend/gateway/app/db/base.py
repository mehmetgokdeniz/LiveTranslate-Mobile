"""Async SQLAlchemy 2.0 base, engine builder, and session factory."""

from sqlalchemy.ext.asyncio import (
    AsyncEngine,
    AsyncSession,
    async_sessionmaker,
    create_async_engine,
)
from sqlalchemy.orm import DeclarativeBase


class Base(DeclarativeBase):
    """Shared SQLAlchemy 2.0 Declarative Base for Cloud PostgreSQL ORM models."""


def create_db_engine(database_url: str) -> AsyncEngine:
    """Create production-pooled AsyncEngine for PostgreSQL or lightweight engine for SQLite."""
    if database_url.startswith("sqlite"):
        return create_async_engine(database_url, future=True)
    return create_async_engine(
        database_url,
        pool_size=20,
        max_overflow=10,
        pool_pre_ping=True,
        future=True,
    )


def create_session_factory(engine: AsyncEngine) -> async_sessionmaker[AsyncSession]:
    """Create AsyncSession maker with expire_on_commit disabled for clean DTO mapping."""
    return async_sessionmaker(bind=engine, class_=AsyncSession, expire_on_commit=False)
