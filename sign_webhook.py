"""Generate a signed mock payment webhook for Swagger UI."""

import getpass
import hashlib
import hmac
import json
import os
import re
import warnings
from datetime import datetime, timezone
from decimal import Decimal
from uuid import UUID, uuid4


def main():
    payment_id = str(UUID(input("paymentId da cobranca: ").strip()))
    amount = input("Valor da cobranca (ex.: 131000.00): ").strip()
    if not re.fullmatch(r"[0-9]{1,17}\.[0-9]{2}", amount) or Decimal(amount) <= 0:
        raise ValueError("Informe um valor positivo com duas casas decimais.")

    status = input("Resultado [APPROVED/DECLINED] (APPROVED): ").strip().upper() or "APPROVED"
    if status not in {"APPROVED", "DECLINED"}:
        raise ValueError("Use APPROVED ou DECLINED.")

    secret = os.environ.get("PAYMENT_WEBHOOK_SECRET")
    if not secret:
        with warnings.catch_warnings():
            warnings.simplefilter("error", getpass.GetPassWarning)
            secret = getpass.getpass("PAYMENT_WEBHOOK_SECRET: ")
    key = secret.encode("utf-8")
    if len(key) < 32:
        raise ValueError("PAYMENT_WEBHOOK_SECRET deve ter ao menos 32 bytes UTF-8.")

    now = datetime.now(timezone.utc)
    timestamp = str(int(now.timestamp()))
    body = json.dumps({
        "eventId": str(uuid4()),
        "paymentId": payment_id,
        "status": status,
        "amount": amount,
        "currency": "BRL",
        "occurredAt": now.isoformat(timespec="milliseconds").replace("+00:00", "Z"),
    }, separators=(",", ":"))
    signature = hmac.new(key, f"{timestamp}.{body}".encode("utf-8"), hashlib.sha256).hexdigest()

    print(f"\nX-Webhook-Timestamp: {timestamp}")
    print(f"X-Webhook-Signature: sha256={signature}")
    print(f"\nRequest body (application/json):\n{body}")


if __name__ == "__main__":
    try:
        main()
    except getpass.GetPassWarning:
        raise SystemExit("Use um terminal interativo para digitar o segredo sem eco.") from None
    except (ValueError, EOFError) as error:
        raise SystemExit(str(error) or "Entrada interrompida.") from None
