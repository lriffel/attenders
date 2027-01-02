import smtplib
from email.message import EmailMessage

from . import config


def smtp_configured() -> bool:
    return bool(config.SMTP_HOST and config.SMTP_PORT and config.SMTP_PASSWORD)


def format_person(person: dict) -> str:
    first = (person.get("first_name") or "").strip()
    last = (person.get("last_name") or "").strip()
    return f"{first} {last}".strip()


def person_sort_key(person: dict) -> tuple:
    last = (person.get("last_name") or "").strip()
    first = (person.get("first_name") or "").strip()
    return (0 if last else 1, last.lower(), first.lower())


def build_message(
    church_name: str,
    service_name: str,
    service_date: str,
    attendees: list[dict],
) -> EmailMessage:
    ordered = sorted(attendees, key=person_sort_key)
    lines = [
        f"{church_name} — {service_name}",
        service_date,
        "",
        f"Headcount: {len(ordered)}",
        "",
    ]
    lines.extend(format_person(person) for person in ordered)
    body = "\n".join(lines) + "\n"

    message = EmailMessage()
    message["Subject"] = f"{church_name} {service_name} attendance {service_date}"
    message["From"] = config.MAIL_FROM
    message["To"] = ", ".join(config.MAIL_RECIPIENTS)
    message.set_content(body)
    return message


def send_attendance_email(
    church_name: str,
    service_name: str,
    service_date: str,
    attendees: list[dict],
) -> bool:
    """Send the close-of-service email. Failures are skipped."""
    if not smtp_configured():
        return False
    try:
        port = int(config.SMTP_PORT)
        message = build_message(church_name, service_name, service_date, attendees)
        username = config.SMTP_USERNAME or config.MAIL_FROM
        with smtplib.SMTP(config.SMTP_HOST, port, timeout=20) as smtp:
            if config.SMTP_USE_TLS:
                smtp.starttls()
            smtp.login(username, config.SMTP_PASSWORD)
            smtp.send_message(message)
        return True
    except Exception:
        return False
