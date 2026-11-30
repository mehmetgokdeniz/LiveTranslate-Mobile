# Database Schema & Persistence Specification

LiveTranslate Mobile uses a **Dual-Persistence Architecture**:
1. **Cloud Database (PostgreSQL 16 + SQLAlchemy 2.0 Async + Alembic):** Authoritative store for Cloud user accounts, refresh tokens, subscriptions, immutable quota ledger, and opt-in Pro Cloud Sync.
2. **On-Device Database (Android Room SQLite):** Local-first store for subtitle history, vocabulary notebook, and custom glossaries. Operates 100% independently in `SELF_HOSTED` and `FREE` modes, and syncs incrementally in `PRO` mode when opted in.

> **Privacy Invariant:** Neither PostgreSQL nor Room SQLite contains any column or BLOB capable of storing raw PCM audio, Opus packets, or video frames.

---

## 1. Cloud PostgreSQL Entity-Relationship Diagram

```mermaid
erDiagram
    users ||--o{ refresh_tokens : "owns"
    users ||--|| user_quotas : "has"
    users ||--o{ quota_ledger_entries : "accrues"
    users ||--o{ subscriptions : "holds"
    users ||--o{ translation_sessions : "starts"
    users ||--o{ custom_glossaries : "defines"
    custom_glossaries ||--o{ glossary_terms : "contains"
    users ||--o{ history_sessions : "syncs"
    history_sessions ||--o{ history_utterances : "records"
    users ||--o{ vocabulary_entries : "saves"
    translation_sessions ||--o{ quota_ledger_entries : "debits"

    users {
        uuid id PK
        varchar email UK
        varchar password_hash
        varchar google_sub UK
        varchar display_name
        varchar role
        varchar subscription_tier
        boolean cloud_sync_enabled
        int failed_login_attempts
        timestamptz locked_until
        timestamptz created_at
        timestamptz updated_at
    }

    refresh_tokens {
        uuid id PK
        uuid user_id FK
        uuid family_id
        varchar token_hash UK
        boolean is_revoked
        timestamptz expires_at
        timestamptz created_at
    }

    user_quotas {
        uuid user_id PK,FK
        bigint remaining_seconds
        bigint cycle_allowance_seconds
        timestamptz cycle_start_at
        timestamptz cycle_end_at
        timestamptz updated_at
    }

    quota_ledger_entries {
        uuid id PK
        uuid user_id FK
        uuid session_id FK
        bigint delta_seconds
        bigint balance_after_seconds
        varchar reason
        varchar idempotency_key UK
        varchar note
        timestamptz created_at
    }

    subscriptions {
        uuid id PK
        uuid user_id FK
        varchar provider
        varchar product_id
        varchar purchase_token UK
        varchar status
        timestamptz starts_at
        timestamptz expires_at
        timestamptz updated_at
    }

    translation_sessions {
        uuid id PK
        uuid user_id FK
        varchar source_lang
        varchar target_lang
        varchar translation_quality
        varchar worker_id
        bigint total_speech_seconds
        varchar close_reason
        timestamptz started_at
        timestamptz ended_at
    }

    custom_glossaries {
        uuid id PK
        uuid user_id FK
        varchar name
        varchar source_lang
        varchar target_lang
        boolean is_deleted
        timestamptz created_at
        timestamptz updated_at
    }

    glossary_terms {
        uuid id PK
        uuid glossary_id FK
        varchar source_term
        varchar target_term
        int sort_order
    }

    history_sessions {
        uuid id PK
        uuid user_id FK
        varchar title
        varchar source_lang
        varchar target_lang
        int utterance_count
        boolean is_deleted
        timestamptz started_at
        timestamptz ended_at
        timestamptz updated_at
    }

    history_utterances {
        uuid id PK
        uuid history_session_id FK
        int utt_id
        text source_text
        text translated_text
        varchar speaker
        boolean polished_by_llm
        timestamptz spoken_at
    }

    vocabulary_entries {
        uuid id PK
        uuid user_id FK
        varchar term
        varchar translation
        varchar source_lang
        varchar target_lang
        text context_source_sentence
        text context_translated_sentence
        boolean is_deleted
        timestamptz created_at
        timestamptz updated_at
    }
```

---

## 2. Cloud PostgreSQL DDL Specification

```sql
CREATE EXTENSION IF NOT EXISTS "pgcrypto";

CREATE TYPE user_role_enum AS ENUM ('USER_FREE', 'USER_PRO', 'ADMIN');
CREATE TYPE subscription_tier_enum AS ENUM ('FREE', 'PRO');
CREATE TYPE subscription_status_enum AS ENUM ('ACTIVE', 'GRACE_PERIOD', 'CANCELED', 'EXPIRED', 'REVOKED');
CREATE TYPE translation_quality_enum AS ENUM ('DRAFT_ONLY', 'HYBRID');
CREATE TYPE quota_ledger_reason_enum AS ENUM ('CYCLE_GRANT', 'SESSION_DEBIT', 'UPGRADE_BONUS', 'ADMIN_ADJUSTMENT');

CREATE TABLE users (
    id                    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email                 VARCHAR(255) NOT NULL,
    password_hash         VARCHAR(255) NULL,
    google_sub            VARCHAR(255) NULL UNIQUE,
    display_name          VARCHAR(80)  NOT NULL,
    role                  user_role_enum NOT NULL DEFAULT 'USER_FREE',
    subscription_tier     subscription_tier_enum NOT NULL DEFAULT 'FREE',
    cloud_sync_enabled    BOOLEAN NOT NULL DEFAULT FALSE,
    failed_login_attempts INTEGER NOT NULL DEFAULT 0 CHECK (failed_login_attempts >= 0),
    locked_until          TIMESTAMPTZ NULL,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_auth_provider CHECK (password_hash IS NOT NULL OR google_sub IS NOT NULL)
);
CREATE UNIQUE INDEX uq_users_email_lower ON users (LOWER(email));

CREATE TABLE refresh_tokens (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    family_id   UUID NOT NULL,
    token_hash  VARCHAR(64) NOT NULL UNIQUE,
    is_revoked  BOOLEAN NOT NULL DEFAULT FALSE,
    expires_at  TIMESTAMPTZ NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX ix_refresh_tokens_user_family ON refresh_tokens (user_id, family_id);
CREATE INDEX ix_refresh_tokens_expires_at ON refresh_tokens (expires_at);

CREATE TABLE user_quotas (
    user_id                 UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    remaining_seconds       BIGINT NOT NULL CHECK (remaining_seconds >= 0),
    cycle_allowance_seconds BIGINT NOT NULL CHECK (cycle_allowance_seconds > 0),
    cycle_start_at          TIMESTAMPTZ NOT NULL,
    cycle_end_at            TIMESTAMPTZ NOT NULL,
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_cycle_window CHECK (cycle_end_at > cycle_start_at)
);
CREATE INDEX ix_user_quotas_cycle_end ON user_quotas (cycle_end_at);

CREATE TABLE translation_sessions (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id              UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    source_lang          VARCHAR(10) NOT NULL,
    target_lang          VARCHAR(10) NOT NULL,
    translation_quality  translation_quality_enum NOT NULL,
    worker_id            VARCHAR(100) NOT NULL,
    total_speech_seconds BIGINT NOT NULL DEFAULT 0 CHECK (total_speech_seconds >= 0),
    close_reason         VARCHAR(64) NULL,
    started_at           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ended_at             TIMESTAMPTZ NULL
);
CREATE INDEX ix_translation_sessions_user_started ON translation_sessions (user_id, started_at DESC);

CREATE TABLE quota_ledger_entries (
    id                    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id               UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    session_id            UUID NULL REFERENCES translation_sessions(id) ON DELETE SET NULL,
    delta_seconds         BIGINT NOT NULL,
    balance_after_seconds BIGINT NOT NULL CHECK (balance_after_seconds >= 0),
    reason                quota_ledger_reason_enum NOT NULL,
    idempotency_key       VARCHAR(160) NULL UNIQUE,
    note                  VARCHAR(200) NULL,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX ix_quota_ledger_user_created ON quota_ledger_entries (user_id, created_at DESC);

CREATE TABLE subscriptions (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id        UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    provider       VARCHAR(32) NOT NULL DEFAULT 'GOOGLE_PLAY',
    product_id     VARCHAR(100) NOT NULL,
    purchase_token VARCHAR(512) NOT NULL UNIQUE,
    status         subscription_status_enum NOT NULL,
    starts_at      TIMESTAMPTZ NOT NULL,
    expires_at     TIMESTAMPTZ NOT NULL,
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX ix_subscriptions_user_status ON subscriptions (user_id, status);

CREATE TABLE custom_glossaries (
    id          UUID PRIMARY KEY,
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name        VARCHAR(60) NOT NULL,
    source_lang VARCHAR(10) NOT NULL,
    target_lang VARCHAR(10) NOT NULL,
    is_deleted  BOOLEAN NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX ix_custom_glossaries_user_updated ON custom_glossaries (user_id, updated_at DESC);

CREATE TABLE glossary_terms (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    glossary_id UUID NOT NULL REFERENCES custom_glossaries(id) ON DELETE CASCADE,
    source_term VARCHAR(80) NOT NULL,
    target_term VARCHAR(80) NOT NULL,
    sort_order  INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT uq_glossary_source_term UNIQUE (glossary_id, source_term)
);

CREATE TABLE history_sessions (
    id              UUID PRIMARY KEY,
    user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title           VARCHAR(120) NOT NULL,
    source_lang     VARCHAR(10) NOT NULL,
    target_lang     VARCHAR(10) NOT NULL,
    utterance_count INTEGER NOT NULL DEFAULT 0 CHECK (utterance_count >= 0),
    is_deleted      BOOLEAN NOT NULL DEFAULT FALSE,
    started_at      TIMESTAMPTZ NOT NULL,
    ended_at        TIMESTAMPTZ NULL,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX ix_history_sessions_user_updated ON history_sessions (user_id, updated_at DESC);

CREATE TABLE history_utterances (
    id                 UUID PRIMARY KEY,
    history_session_id UUID NOT NULL REFERENCES history_sessions(id) ON DELETE CASCADE,
    utt_id             INTEGER NOT NULL CHECK (utt_id > 0),
    source_text        TEXT NOT NULL,
    translated_text    TEXT NOT NULL,
    speaker            VARCHAR(16) NULL,
    polished_by_llm    BOOLEAN NOT NULL DEFAULT FALSE,
    spoken_at          TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_history_session_utt UNIQUE (history_session_id, utt_id)
);

CREATE TABLE vocabulary_entries (
    id                          UUID PRIMARY KEY,
    user_id                     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    term                        VARCHAR(120) NOT NULL,
    translation                 VARCHAR(200) NOT NULL,
    source_lang                 VARCHAR(10) NOT NULL,
    target_lang                 VARCHAR(10) NOT NULL,
    context_source_sentence     TEXT NULL,
    context_translated_sentence TEXT NULL,
    is_deleted                  BOOLEAN NOT NULL DEFAULT FALSE,
    created_at                  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at                  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX ix_vocabulary_user_updated ON vocabulary_entries (user_id, updated_at DESC);
```

---

## 3. Android Local Room SQLite Schema (`SubtitleDatabase`, version = 1)

All Room entities use client-generated UUID v4 primary keys (`String`) so local-first records seamlessly sync to PostgreSQL without ID remapping.

| Room Table | Columns & Exact Kotlin Types | Foreign Keys & Cascade | Indexes |
| :--- | :--- | :--- | :--- |
| `history_sessions` | `id: String` (PK), `title: String`, `source_lang: String`, `target_lang: String`, `utterance_count: Int`, `sync_status: SyncStatus`, `is_deleted: Boolean`, `started_at_utc_ms: Long`, `ended_at_utc_ms: Long?`, `updated_at_utc_ms: Long` | None | `(is_deleted, started_at_utc_ms DESC)`, `(sync_status)` |
| `history_utterances` | `id: String` (PK), `history_session_id: String`, `utt_id: Int`, `source_text: String`, `translated_text: String`, `speaker: String?`, `polished_by_llm: Boolean`, `spoken_at_utc_ms: Long` | `history_session_id` -> `history_sessions.id` (`ON DELETE CASCADE`) | `UNIQUE(history_session_id, utt_id)` |
| `history_utterances_fts` | Room `@Fts4(contentEntity = HistoryUtteranceEntity::class)` indexing `source_text`, `translated_text` | Virtual FTS4 table | Built-in full-text search index |
| `vocabulary_entries` | `id: String` (PK), `term: String`, `translation: String`, `source_lang: String`, `target_lang: String`, `context_source_sentence: String?`, `context_translated_sentence: String?`, `sync_status: SyncStatus`, `is_deleted: Boolean`, `created_at_utc_ms: Long`, `updated_at_utc_ms: Long` | None | `(is_deleted, created_at_utc_ms DESC)`, `(sync_status)` |
| `custom_glossaries` | `id: String` (PK), `name: String`, `source_lang: String`, `target_lang: String`, `sync_status: SyncStatus`, `is_deleted: Boolean`, `created_at_utc_ms: Long`, `updated_at_utc_ms: Long` | None | `(is_deleted, updated_at_utc_ms DESC)`, `(sync_status)` |
| `glossary_terms` | `id: String` (PK), `glossary_id: String`, `source_term: String`, `target_term: String`, `sort_order: Int` | `glossary_id` -> `custom_glossaries.id` (`ON DELETE CASCADE`) | `UNIQUE(glossary_id, source_term)` |

---

## 4. Android Jetpack DataStore Preferences (`user_prefs.preferences_pb`)

| Key | Type | Default | Constraints / Purpose |
| :--- | :--- | :--- | :--- |
| `connection_mode` | `String` (`ConnectionMode`) | `"CLOUD"` | `"CLOUD"` or `"SELF_HOSTED"` |
| `custom_server_url` | `String` | `""` | Validated `wss://` (or private-LAN `ws://`) URL |
| `source_lang` | `String` | `"auto"` | ISO-639-1 or `"auto"` |
| `target_lang` | `String` | `"tr"` | ISO-639-1 target subtitle language |
| `preferred_quality` | `String` (`TranslationQuality`) | `"HYBRID"` | Auto-falls back to `DRAFT_ONLY` on `FREE` tier |
| `active_glossary_id` | `String?` | `null` | Selected `CustomGlossary.id` |
| `overlay_font_size_sp` | `Int` | `18` | Range `14..28` |
| `overlay_bg_opacity_pct` | `Int` | `68` | Range `0..90` |
| `overlay_max_lines` | `Int` | `3` | Range `2..4` |
| `overlay_show_source_text` | `Boolean` | `false` | Dual-language toggle |
| `overlay_portrait_y_ratio` | `Float` | `0.70f` | Range `0.15f..0.85f` |
| `overlay_landscape_y_ratio` | `Float` | `0.84f` | Range `0.15f..0.90f` |
| `overlay_click_through_locked` | `Boolean` | `false` | Persisted lock preference |
| `cloud_sync_enabled` | `Boolean` | `false` | Opt-in Pro Cloud Sync toggle |
| `last_sync_cursor_iso` | `String?` | `null` | Watermark for `/api/v1/sync/pull` |

---

## 5. Seed & Reference Data Rules

- **Production Guard (Mandatory):** `backend/gateway/scripts/seed.py` MUST check `if settings.APP_ENV == "production": raise RuntimeError("Destructive seed forbidden in production")` at entry line 1.
- **Development Seed Only:** Creates 3 test accounts (`free@dev.local`, `pro@dev.local`, `admin@dev.local`) with deterministic Argon2id passwords, active `user_quotas`, and 1 sample `"Tech & Dev"` glossary. Never bundled in production Docker images or Android APK builds.
- **Android Built-in Language Catalog:** Static Kotlin immutable registry (`SupportedLanguageCatalog`) listing supported ISO-639-1 / NLLW language codes (`auto`, `tr`, `en`, `ja`, `ko`, `de`, `fr`, `es`, `it`, `pt`, `ru`, `zh`, `ar`, `hi`, `nl`, `pl`, `sv`, `uk`, etc.) with native display names.
