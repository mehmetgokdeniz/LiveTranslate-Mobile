FROM python:3.12.13-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PYTHONPATH=/app:/app/shared

WORKDIR /app

RUN useradd --create-home --shell /bin/bash appuser

COPY pyproject.toml ./
COPY shared/ ./shared/
COPY gateway/ ./gateway/
COPY worker/ ./worker/

RUN pip install --no-cache-dir --upgrade pip \
    && pip install --no-cache-dir .

USER appuser
EXPOSE 8000

CMD ["uvicorn", "gateway.app.main:create_app", "--factory", "--host", "0.0.0.0", "--port", "8000"]
