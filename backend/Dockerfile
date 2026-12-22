# Backend image shared by the API, Celery Worker, Scheduler, and Dispatcher.
# Each process uses its own command; API never initializes worker code and
# worker/scheduler processes never initialize FastAPI.
FROM python:3.12-slim
WORKDIR /srv/hamsafar-backend
COPY pyproject.toml ./
COPY alembic.ini ./
COPY app ./app
COPY migrations ./migrations
RUN pip install --no-cache-dir .
EXPOSE 8000
CMD ["python", "-m", "app.main"]
# Worker:     python -m app.workers.worker
# Scheduler:  python -m app.workers.scheduler
# Dispatcher: python -m app.workers.dispatcher
# Dead-letter operations: python -m app.workers.dead_letters list
