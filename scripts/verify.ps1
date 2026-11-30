#!/usr/bin/env pwsh
Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")

Write-Host "=== [1/2] Backend Verify (ruff + mypy --strict + pytest) ===" -ForegroundColor Cyan
Push-Location (Join-Path $RepoRoot "backend")
try {
    uv run ruff check .
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    uv run ruff format --check .
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    uv run mypy --strict shared/livetranslate_shared gateway/app worker/app
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    uv run pytest -v
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} finally {
    Pop-Location
}

Write-Host "=== [2/2] Android Verify (ktlintCheck + detekt + testDebugUnitTest + assembleDebug) ===" -ForegroundColor Cyan
Push-Location (Join-Path $RepoRoot "android-app")
try {
    & .\gradlew.bat :app:ktlintCheck :app:detekt :app:testDebugUnitTest :app:assembleDebug
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} finally {
    Pop-Location
}

Write-Host "=== ALL VERIFY GATES PASSED ===" -ForegroundColor Green
