# Setup

Short notes for the Windows computer and the Android tablet.

## Windows computer

1. Install Docker Desktop for Windows 11 64-bit. Turn on **Start Docker Desktop when you sign in**.
2. Copy this project folder onto the computer. Keep it as a git clone so updates can be pulled. Git for Windows is needed for `update-attenders.bat`.
3. Copy `.env.example` to `.env`.
4. Set `BACKUP_HOST_PATH` to the backup folder. The planned folder is `..\Church\Other\Attenders`. Confirm the full OneDrive path on this computer, for example `C:\Users\Owner\OneDrive\Church\Other\Attenders`. Create the folder if it is missing.
5. Leave `SMTP_HOST`, `SMTP_PORT`, and `SMTP_PASSWORD` empty until the mail settings are confirmed. Then fill them in. Recipients and the from-address are already set:
   - From: `streaming@lauderdalebaptist.org`
   - To: `lriffel@gmail.com`, `pastor@lauderdalebaptist.org`
6. Set `ADMIN_OVERRIDE_PASSWORD` to a password of at least four characters. This value is used only when the database is first created. After that, the hash lives in SQLite.
7. From the project folder, run:

```bat
docker compose up -d --build
```

The server listens on port 8080. `restart: unless-stopped` brings it back when Docker starts, including after the computer boots and you sign in.

To review a change after it is merged to `main`, start Docker Desktop, then from the project folder run:

```bat
update-attenders.bat
```

That one script pulls the latest `main` (it does not merge an open pull request), stops the Docker attendance server if it is running, rebuilds and starts it, loads any missing FLBC and MBBC roster names without removing recorded attendance, and installs `dist\attenders.apk` when an Android emulator is running and `adb` is available. If no emulator is running, it says so and continues. At the end it prints server health, whether the APK was installed, and any step that failed.

To change the admin override password later:

```bat
docker compose exec attenders python -m app.cli set-admin-password
```

To load the FLBC and MBBC roster names into the running Docker database, from the project folder run:

```bat
docker compose exec attenders python -m app.cli load-rosters
```

This works on a new database and on a database that already has attendance. It does not remove recorded attendance. A person already on that church's roster with the same first name, last name, and family name is skipped. `update-attenders.bat` runs this load after it rebuilds the server. You can also run the command again after `docker compose up -d --build` if the server image was rebuilt.

Helpers are added or removed only in the database:

```bat
docker compose exec attenders python -m app.cli add-helper Jordan
docker compose exec attenders python -m app.cli remove-helper Jordan
docker compose exec attenders python -m app.cli list-helpers
```

A new helper's first password is the same as the username.

Find the computer's Wi-Fi IPv4 address with `ipconfig`. The tablet uses that address. Allow TCP port 8080 through Windows Firewall if the tablet cannot connect.

The database file is `data\attenders.db`. The monthly backup is `attenders-backup.db` in the backup folder. Only the latest copy is kept. The backup runs after the first service close of the month reaches the computer.

## Tablet

1. Copy `dist\attenders.apk` onto the tablet.
2. Open the file and allow install from that source if Android asks.
3. Start the app. Enter the Windows computer IP address.
4. Pick a helper name. The first password is the same as the name: Alice, Leigh, Matthew, Luke, Andrew, Melissa, Angela.
5. Change the password from **More** after login.

If the computer address changes, use **Change computer address** on the login screen.

If Wi-Fi drops, keep marking. Closing the service still works. If the marks have not reached the computer, the app says it cannot connect, cannot send the email, and will upload when the computer is available again.
