# Role-Based Access Control (RBAC) & Data Isolation Specification

## 1. Roles Hierarchy & Authentication States

| Role | Auth State | Connection Mode | Capabilities Summary |
| :--- | :--- | :--- | :--- |
| `GUEST_SELF_HOSTED` | Unauthenticated (Optional user-defined `SELF_HOSTED_API_KEY`) | `SELF_HOSTED` | Unlimited live translation against user's own server; local Room history, local vocabulary, local custom glossaries. Zero Cloud API access. |
| `USER_FREE` | Authenticated Cloud JWT (`role=USER_FREE`) | `CLOUD` | `1,800 s`/cycle speech-active quota, `DRAFT_ONLY` (`NLLW`) live streaming (`1` concurrent session), local Room history/vocabulary/glossaries, Google Play upgrade flow. |
| `USER_PRO` | Authenticated Cloud JWT (`role=USER_PRO`) | `CLOUD` | `36,000 s`/cycle speech-active quota, `HYBRID` (`NLLW` + contextual LLM) live streaming (`2` concurrent sessions), Custom Glossaries injected into Cloud LLM, opt-in PostgreSQL Cloud Sync. |
| `ADMIN` | Authenticated Cloud JWT (`role=ADMIN`, MFA/restricted provisioning) | `CLOUD` (Ops API) | Read-only GPU worker pool telemetry, audited manual quota adjustments (`ADMIN_ADJUSTMENT`). Cannot read user subtitle history or vocabulary content (privacy wall). |

---

## 2. Exhaustive Resource & Action Permission Matrix

| Resource / Action | `GUEST_SELF_HOSTED` | `USER_FREE` | `USER_PRO` | `ADMIN` |
| :--- | :---: | :---: | :---: | :---: |
| **Android Local Features (On-Device)** | | | | |
| Capture internal audio & floating overlay | ✅ | ✅ | ✅ | N/A |
| Local Room DB History (CRUD, Search, Export `.srt`) | ✅ Local | ✅ Local | ✅ Local | N/A |
| Local Vocabulary Notebook (CRUD) | ✅ Local | ✅ Local | ✅ Local | N/A |
| Local Custom Glossaries (CRUD) | ✅ Local (sent to own server) | ✅ Local (preview/prep only) | ✅ Local + Cloud | N/A |
| **WebSocket Streaming (`/v1/stream`)** | | | | |
| Stream to Custom Self-Hosted Server | ✅ Unlimited | ✅ (in `SELF_HOSTED` mode) | ✅ (in `SELF_HOSTED` mode) | N/A |
| Cloud Stream (`quality=draft_only`) | ❌ | ✅ (`remaining_seconds > 0`, max `1`) | ✅ (`remaining_seconds > 0`, max `2`) | ❌ |
| Cloud Stream (`quality=hybrid` + LLM Glossary) | ❌ | ❌ (auto-downgrades to `draft_only`) | ✅ (`remaining_seconds > 0`, max `2`) | ❌ |
| Resume Cloud Session (`resume_session_id`) | ❌ | ✅ Own session only | ✅ Own session only | ❌ |
| **Account, Quota & Billing (`/api/v1/*`)** | | | | |
| Read/Update Own Profile (`GET/PATCH /users/me`) | ❌ | ✅ Own Only | ✅ Own Only | ✅ Own Only |
| Delete Own Cloud Account (`DELETE /users/me`) | ❌ | ✅ Own Only | ✅ Own Only | ❌ |
| Read Own Quota Ledger (`GET /quota/ledger`) | ❌ | ✅ Own Only | ✅ Own Only | ❌ |
| Verify Google Play Purchase (`POST /billing/google/verify`) | ❌ | ✅ Own Only | ✅ Own Only | ❌ |
| Enable Cloud Sync (`cloud_sync_enabled=true`) | ❌ | ❌ (`403 AUTH_FORBIDDEN_TIER`) | ✅ Own Only | ❌ |
| **Cloud Sync & Cloud Glossaries** | | | | |
| Cloud Glossaries CRUD (`/api/v1/glossaries/*`) | ❌ | ❌ (`403 AUTH_FORBIDDEN_TIER`) | ✅ Own Only (max `20`) | ❌ |
| Cloud History & Vocab Sync (`/api/v1/sync/*`) | ❌ | ❌ (`403 AUTH_FORBIDDEN_TIER`) | ✅ Own Only (`sync_enabled=true`) | ❌ |
| **Operations / Admin (`/api/v1/admin/*`)** | | | | |
| Inspect GPU Worker Pool (`/admin/workers`) | ❌ | ❌ (`403 AUTH_FORBIDDEN_ROLE`) | ❌ (`403 AUTH_FORBIDDEN_ROLE`) | ✅ |
| Manual Quota Adjustment (`/admin/users/{id}/quota-adjustment`) | ❌ | ❌ (`403 AUTH_FORBIDDEN_ROLE`) | ❌ (`403 AUTH_FORBIDDEN_ROLE`) | ✅ (Audited) |
| Read Another User's History/Vocabulary/Glossaries | ❌ | ❌ | ❌ | ❌ (Strictly Forbidden) |

---

## 3. Multi-Tenant Isolation & Anti-IDOR / BOLA Enforcement Rules

1. **Mandatory JWT Principal Scoping:** Every repository query touching user-owned Cloud tables (`user_quotas`, `quota_ledger_entries`, `subscriptions`, `translation_sessions`, `custom_glossaries`, `history_sessions`, `vocabulary_entries`) MUST take `authenticated_user_id: UUID` directly from the verified JWT `sub` claim—NEVER from a request body or URL path parameter (except audited `ADMIN` quota adjustments).
2. **No Existence Oracle (404 Masking):** If `USER_PRO` A requests `DELETE /api/v1/glossaries/{id}` where `{id}` belongs to User B, the repository query filters `WHERE id = :id AND user_id = :authenticated_user_id` and returns `404 RESOURCE_NOT_FOUND` (never `403`, avoiding resource ID enumeration).
3. **WebSocket `resume_session_id` Ownership Lock:** Before reattaching a reconnecting WebSocket to a cached worker session in Redis, the Gateway MUST verify `redis_session.user_id == jwt.sub`. Mismatches reject immediately with WS `4001` (`AUTH_UNAUTHORIZED`).
4. **Field-Level Visibility Filtering:**
   - `password_hash`, `failed_login_attempts`, `locked_until`, `token_hash`, and `purchase_token` are strictly internal DB columns and MUST NEVER appear in any Pydantic response DTO or structured log line.
   - `ADMIN` endpoints expose only operational aggregates (`worker_id`, `active_sessions`, `remaining_seconds`), never user subtitle transcripts or vocabulary text.
5. **Client-Side Tamper Resistance:** Even if a modified Android APK sends `quality=hybrid` or `cloud_sync_enabled=true` with a `USER_FREE` JWT, the Gateway checks the authoritative PostgreSQL/JWT `subscription_tier` and enforces `DRAFT_ONLY` / `403 AUTH_FORBIDDEN_TIER`.
