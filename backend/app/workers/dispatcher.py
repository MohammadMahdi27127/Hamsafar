"""Independent outbox dispatcher process entrypoint."""
from __future__ import annotations

import asyncio
import json
import logging
import signal

from app.core.config import Settings
from app.workers.celery_app import create_celery_app
from app.workers.outbox import CeleryPublisher, OutboxDispatcher

logger = logging.getLogger(__name__)


async def run_dispatcher_forever(
    settings: Settings,
    dispatcher: OutboxDispatcher,
    *,
    stop_event: asyncio.Event | None = None,
) -> None:
    stop = stop_event or asyncio.Event()
    while not stop.is_set():
        try:
            result = await dispatcher.dispatch_once()
            logger.info("dispatcher_tick claimed=%d", len(result["dispatched"]))
        except Exception as exc:  # noqa: BLE001 - long-running process boundary
            logger.error("dispatcher_tick_failed type=%s", type(exc).__name__)
        try:
            await asyncio.wait_for(stop.wait(), timeout=settings.scheduler_poll_seconds)
        except asyncio.TimeoutError:
            pass


async def _run_cli(once: bool, worker_id: str | None) -> None:
    from app.core.logging import configure_logging
    from app.db.session import create_database_runtime

    settings = Settings()
    settings.validate_for_worker_startup()
    configure_logging(settings.log_level)
    runtime = create_database_runtime(settings)
    publisher = CeleryPublisher(create_celery_app(settings))
    dispatcher = OutboxDispatcher(
        runtime.session_factory, settings, publisher, worker_id=worker_id,
    )
    try:
        if once:
            print(json.dumps(await dispatcher.dispatch_once(), sort_keys=True))
        else:
            stop = asyncio.Event()
            loop = asyncio.get_running_loop()
            for sig in (signal.SIGINT, signal.SIGTERM):
                try:
                    loop.add_signal_handler(sig, stop.set)
                except (NotImplementedError, RuntimeError):
                    pass
            await run_dispatcher_forever(settings, dispatcher, stop_event=stop)
    finally:
        await runtime.dispose()


def main(argv: list[str] | None = None) -> None:
    import argparse

    parser = argparse.ArgumentParser(description="Hamsafar outbox dispatcher")
    parser.add_argument("--once", action="store_true")
    parser.add_argument("--worker-id", default=None)
    args = parser.parse_args(argv)
    asyncio.run(_run_cli(args.once, args.worker_id))


if __name__ == "__main__":
    main()


__all__ = ["main", "run_dispatcher_forever"]
