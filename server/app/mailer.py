import smtplib
from email.message import EmailMessage

from . import config
from .rosters import family_name_for


def smtp_configured() -> bool:
    return bool(config.SMTP_HOST and config.SMTP_PORT and config.SMTP_PASSWORD)


def format_person(person: dict) -> str:
    family = (person.get("family_name") or "").strip()
    first = (person.get("first_name") or "").strip()
    last = (person.get("last_name") or "").strip()
    name = f"{first} {last}".strip()
    default_family = family_name_for(first, last)
    if family.lower() == default_family.lower():
        return name
    if last:
        return f"{family}, {first} {last}"
    return f"{family}, {first}"


def build_message(
    church_name: str,
    service_name: str,
    service_date: str,
    attendees: list[dict],
) -> EmailMessage:
    ordered = sorted(
        attendees,
        key=lambda p: (p["family_name"].lower(), p["first_name"].lower()),
    )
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
