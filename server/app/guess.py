from datetime import datetime, time, timedelta

from .timeutil import EASTERN, now_eastern


# Sunday windows use midpoints between the planned start times.
SUNDAY_WINDOWS = [
    (time(0, 0), "flbc", "flbc-sunday-school"),
    (time(10, 30), "flbc", "flbc-sunday-morning"),
    (time(12, 45), "mbbc", "mbbc-sunday-afternoon"),
    (time(15, 7), "mbbc", "mbbc-sunday-school"),
    (time(16, 22), "mbbc", "mbbc-sunday-evening"),
    (time(17, 30), "flbc", "flbc-sunday-evening"),
]


def guess_church_and_service(when: datetime | None = None) -> dict:
    current = when.astimezone(EASTERN) if when else now_eastern()
    weekday = current.weekday()
    clock = current.time()

    if weekday == 6:
        church_id, service_id = SUNDAY_WINDOWS[0][1], SUNDAY_WINDOWS[0][2]
        for start, church, service in SUNDAY_WINDOWS:
            if clock >= start:
                church_id, service_id = church, service
        return _result(current, church_id, service_id)

    if weekday == 2:
        return _result(current, "flbc", "flbc-wednesday-evening")

    if weekday == 3:
        return _result(current, "mbbc", "mbbc-thursday-evening")

    upcoming = _next_service(current)
    return _result(upcoming[2], upcoming[0], upcoming[1])


def _next_service(current: datetime) -> tuple[str, str, datetime]:
    for days_ahead in range(1, 8):
        day = current + timedelta(days=days_ahead)
        if day.weekday() == 2:
            return "flbc", "flbc-wednesday-evening", day
        if day.weekday() == 3:
            return "mbbc", "mbbc-thursday-evening", day
        if day.weekday() == 6:
            return "flbc", "flbc-sunday-school", day
    return "flbc", "flbc-sunday-morning", current


def _result(current: datetime, church_id: str, service_id: str) -> dict:
    return {
        "church_id": church_id,
        "service_id": service_id,
        "service_date": current.date().isoformat(),
        "timezone": "America/New_York",
        "now": current.isoformat(timespec="seconds"),
    }
