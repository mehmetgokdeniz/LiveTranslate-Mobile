#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

echo "=== [1/2] Backend Verify (ruff + mypy --strict + pytest) ==="
(
  cd "${REPO_ROOT}/backend"
  uv run ruff check .
  uv run ruff format --check .
  uv run mypy --strict shared/livetranslate_shared gateway/app worker/app
  uv run pytest -v
)

echo "=== [2/2] Android Verify (ktlintCheck + detekt + testDebugUnitTest + assembleDebug) ==="
(
  cd "${REPO_ROOT}/android-app"
  ./gradlew :app:ktlintCheck :app:detekt :app:testDebugUnitTest :app:assembleDebug
)

echo "=== ALL VERIFY GATES PASSED ==="
