# Church attendance plan

Status: first version approved for build.

## Devices and network

- Windows 11, 64-bit computer holds the database and server.
- One Android tablet, on a current Android version, runs an installed app for marking attendance. Only one tablet is in use now.
- The app is installed by copying the file onto the tablet. Play Store publishing is not needed for the first version.
- If more tablets are added later, each can mark the same service. There is one shared attendance list, not a separate list per tablet. Each person is recorded as entered by whoever marked them first. Later duplicate marks are discarded.
- Both are on the same Wi-Fi.
- The tablet connects to the Windows computer by an IP address entered on the tablet. The app remembers the last address. If that address changes, someone can type the new one. It is not expected to change often.
- Time zone: Eastern.

## Churches and services

Separate rosters for each church. Names may overlap; the lists stay separate.

FLBC (Fort Lauderdale Baptist Church):

- Sunday School, 10:00 AM
- Sunday Morning, 11:00 AM
- Sunday Evening, 6:00 PM
- Wednesday Evening, 7:00 PM

MBBC (Miami Beach Baptist Church):

- Sunday Afternoon, 2:30 PM
- Sunday School, about 3:45 PM
- Sunday Evening, 5:00 PM
- Thursday Evening, 7:00 PM

## Taking attendance

- A helper marks attendance. Usually one person, sometimes others. People do not check themselves in.
- The app guesses church and service from day and time. The helper can change the guess.
- The helper sees that church's roster and marks who is present.
- A new person can be typed in and is added to the roster immediately.
- A person added during a service is marked present for that service.
- First name is required. Last name is optional.
- Family name is filled from the last name and stays hidden on the tablet. Helpers do not type a family name that matches the last name.
- A Group field appears only when the helper needs it, for a visitor party or people who should stay together with different or unknown last names.
- If last name is missing and no group is entered, family name is the first name in parentheses.
- Existing roster rows whose family name already equals the last name keep working.
- Roster list is sorted by family name. No search box in the first version.
- Helpers can rename or remove people on the roster from the tablet.
- Attendance stays editable after a service. There is no lock.
- Expected-attender lists are a later enhancement.
- Rosters start empty.

## Offline

- If Wi-Fi drops or the Windows computer is unreachable, the tablet saves attendance and syncs when the network is back. This is expected to be rare.
- The tablet does not show an ongoing offline notice while marking. When the helper closes the service, show a message if the marks have not reached the computer yet.
- Closing the service is not blocked while offline. The close is queued on the tablet and sent later, the same way attendance marks are.
- The message says it cannot connect to the computer, cannot send the email, and the upload will happen when the computer is available again.
- When the queued close reaches the database, the email goes out on its own.
- The monthly backup runs only after the first service close of the month actually reaches the computer. If that close was queued while offline, the backup waits until the close arrives.

## Login

- Helper picks their name from a list, then enters a password of at least four characters.
- After login, the tablet stays unlocked while attendance is being marked. It does not lock again after a period of no use.
- Closing the app logs the helper out. There is no separate logout button required.
- Each helper has their own password.
- Initial helpers: Alice, Leigh, Matthew, Luke, Andrew, Melissa, Angela.
- First password is the same as the username. The helper can change it from the tablet.
- Changing a password asks for the current password, then the new one.
- An admin override password, set in the database, can be used in place of the current password.
- The same admin override can reset a helper's password if they forget it. That reset is done from the tablet.
- New helpers are added by hand in the database. Removing helpers is also database only. The tablet does not add or remove helpers.

## Email report

- When a helper marks a service attendance complete, the system emails that one service immediately.
- The computer does not need to stay on overnight. The earlier plan of a next-day 8:00 AM email is replaced.
- Recipients for both churches: lriffel@gmail.com and pastor@lauderdalebaptist.org.
- Send from: streaming@lauderdalebaptist.org.
- Mail host was JustHost, which the user thinks is now 1&1. Exact SMTP settings still need to be confirmed.
- Email names the church, the service, and the date, then the headcount, then the list of attendees. It does not show who marked each person.
- The database records which helper first marked each person present. That detail stays in the database only.
- List order: family name, then first name. Show first name and last name. When a group is set, show the group with the name.
- A service cannot be marked complete with fewer than three people present.
- If fewer than five people are marked present, warn that attendance may not be complete. The helper can go back and keep marking, or confirm and finish anyway.
- Helpers can still edit attendance after marking complete. No corrected email is sent.
- If the email fails to send, skip it. No retry and no failure notice required.

## Server and backup

- Docker on the Windows computer. Nothing is set up yet. Docker is preferred over VirtualBox so the database and server can be copied and moved as a folder.
- The attendance server starts automatically when the Windows computer boots.
- Automatic backup once a month, on the first service close of the month: copy the data to a folder on the same Windows computer. Keep only the latest copy. The backup runs only after that close reaches the computer.
- That folder will be a OneDrive folder, so OneDrive carries the backup off the machine. Path given: `..\Church\Other\Attenders`. The full path on the Windows computer still needs to be confirmed at setup.

## Languages

- Tablet app: Kotlin.
- Server: Python.
- Database: SQLite.

## Later

- Expected attenders on the roster.
- Richer reports.
- More roster fields.
- Search on the tablet.
- Easier helper management.
