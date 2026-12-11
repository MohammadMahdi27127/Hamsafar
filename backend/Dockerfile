# Scaffold placeholder image definition. No services are deployed from this task.
# Phase 2 (Backend Foundation) owns the real image/health/migration wiring.
FROM python:3.12-slim
WORKDIR /srv/hamsafar-backend
COPY pyproject.toml ./
COPY app ./app
RUN pip install --no-cache-dir .
EXPOSE 8000
CMD ["python", "-m", "app.main"]
