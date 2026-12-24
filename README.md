# Attenders

Church attendance for FLBC and MBBC.

- Tablet app: Kotlin Android, installed by copying `dist/attenders.apk`
- Server: Python and SQLite in Docker on the Windows computer

Setup for the computer and tablet: [docs/setup.md](docs/setup.md)

To pull the latest `main` and restart the Windows Docker server, run `update-attenders.bat` from the project folder.

Load the FLBC and MBBC roster names with `docker compose exec attenders python -m app.cli load-rosters`.

The first-version plan is [docs/attendance-plan.md](docs/attendance-plan.md).
