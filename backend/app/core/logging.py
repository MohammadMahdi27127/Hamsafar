"""Central logging configuration (redaction boundary).

Scaffold: configures the root logger only. Application code must never log
tokens, prompts, message bodies, file paths or secrets (Architecture §29/§71);
enforcement belongs to Phase 2 foundation work, not this scaffold.
"""
import logging

def configure_logging(level: str = "INFO") -> None:
    logging.basicConfig(level=getattr(logging, level.upper(), logging.INFO), format="%(asctime)s %(levelname)s %(name)s %(message)s")
