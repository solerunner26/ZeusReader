from __future__ import annotations

import os
import sys
from pathlib import Path

import uvicorn

SERVER_DIR = Path(__file__).resolve().parent
if str(SERVER_DIR) not in sys.path:
    sys.path.insert(0, str(SERVER_DIR))

if __name__ == "__main__":
    # Fail closed: never silently fall back to the old public dev token.
    # For throwaway local development only, opt in explicitly with
    # ZEUS_ALLOW_INSECURE_DEV_TOKEN=1 (binds to localhost in that case).
    from app.config import LEGACY_PUBLIC_TOKEN, generate_pairing_token

    token = os.environ.get("ZEUS_PAIRING_TOKEN", "").strip()
    host = os.environ.get("ZEUS_HOST", "0.0.0.0")
    if not token or token == LEGACY_PUBLIC_TOKEN:
        if os.environ.get("ZEUS_ALLOW_INSECURE_DEV_TOKEN") == "1":
            token = generate_pairing_token()
            os.environ["ZEUS_PAIRING_TOKEN"] = token
            host = "127.0.0.1"
            print(f"[zeus-server] DEV MODE: generated pairing token for this run: {token}")
            print("[zeus-server] DEV MODE: bound to 127.0.0.1 only. Do not use in production.")
        else:
            print(
                "[zeus-server] Refusing to start: ZEUS_PAIRING_TOKEN is not set.\n"
                "  Generate one:  python -c \"import secrets; print(secrets.token_urlsafe(32))\"\n"
                "  Then run:      ZEUS_PAIRING_TOKEN=<token> python run_server.py\n"
                "  For local dev only you may set ZEUS_ALLOW_INSECURE_DEV_TOKEN=1.",
                file=sys.stderr,
            )
            raise SystemExit(2)

    uvicorn.run(
        "app.main:app",
        host=host,
        port=int(os.environ.get("ZEUS_PORT", "8765")),
        reload=False,
    )
