"""Independent Celery Worker process entrypoint (no FastAPI initialization)."""
from __future__ import annotations

import socket
import sys

from app.core.config import Settings
from app.core.logging import configure_logging
from app.workers.celery_app import create_celery_app
from app.workers.routes import DEFAULT_QUEUE, INFRASTRUCTURE_QUEUE


def main(argv: list[str] | None = None) -> None:
    settings = Settings()
    settings.validate_for_worker_startup()
    configure_logging(settings.log_level)
    app = create_celery_app(settings)
    args = list(argv) if argv is not None else sys.argv[1:]
    queues = f"{DEFAULT_QUEUE},{INFRASTRUCTURE_QUEUE}"
    extra: list[str] = []
    index = 0
    while index < len(args):
        arg = args[index]
        if arg in ("-Q", "--queues") and index + 1 < len(args):
            queues = args[index + 1]
            index += 2
            continue
        if arg in ("--loglevel", "--hostname") and index + 1 < len(args):
            index += 2
            continue
        if arg.startswith(("--loglevel=", "--hostname=", "--queues=")):
            index += 1
            continue
        extra.append(arg)
        index += 1
    hostname = f"worker@{socket.gethostname()}"
    app.worker_main([
        "worker",
        "--loglevel", settings.log_level.lower(),
        "-Q", queues,
        "--hostname", hostname,
        *extra,
    ])


if __name__ == "__main__":
    main()


__all__ = ["main"]
