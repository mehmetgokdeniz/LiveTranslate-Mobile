"""Repository layer for users and rotating refresh tokens (strictly typed)."""

from uuid import UUID

from sqlalchemy import func, select, update
from sqlalchemy.ext.asyncio import AsyncSession

from gateway.app.db.models_auth import RefreshToken, User


class UserRepository:
    """Data access for users and refresh_tokens inside caller-managed transactions."""

    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def get_by_id(self, user_id: UUID) -> User | None:
        result = await self._session.execute(select(User).where(User.id == user_id))
        return result.scalar_one_or_none()

    async def get_by_email_ci(self, email: str) -> User | None:
        stmt = select(User).where(func.lower(User.email) == email.lower())
        result = await self._session.execute(stmt)
        return result.scalar_one_or_none()

    async def get_by_google_sub(self, google_sub: str) -> User | None:
        result = await self._session.execute(select(User).where(User.google_sub == google_sub))
        return result.scalar_one_or_none()

    async def get_refresh_token_by_hash(self, token_hash: str) -> RefreshToken | None:
        stmt = select(RefreshToken).where(RefreshToken.token_hash == token_hash)
        result = await self._session.execute(stmt)
        return result.scalar_one_or_none()

    async def revoke_token_family(self, user_id: UUID, family_id: UUID) -> None:
        stmt = (
            update(RefreshToken)
            .where(RefreshToken.user_id == user_id, RefreshToken.family_id == family_id)
            .values(is_revoked=True)
        )
        await self._session.execute(stmt)

    async def revoke_all_user_tokens(self, user_id: UUID) -> None:
        stmt = update(RefreshToken).where(RefreshToken.user_id == user_id).values(is_revoked=True)
        await self._session.execute(stmt)

    def add(self, entity: User | RefreshToken) -> None:
        self._session.add(entity)

    async def delete_user(self, user: User) -> None:
        await self._session.delete(user)
