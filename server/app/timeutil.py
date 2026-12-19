from datetime import datetime
from zoneinfo import ZoneInfo

from . import config


EASTERN = ZoneInfo(config.TIMEZONE)


def now_eastern() -> datetime:
    return datetime.now(EASTERN)


def now_iso() -> str:
    return now_eastern().isoformat(timespec="seconds")


def today_iso() -> str:
    return now_eastern().date().isoformat()
