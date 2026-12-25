# Resolve Desk — IT Help Desk Ticketing System

A local, full-stack Java web application that simulates a business IT service desk. The browser dashboard calls a REST API hosted by Java's built-in HTTP server. The app has account authentication, role-based ticket management, persistent storage, SLA deadlines, report exports, analytics and a light/dark theme.

## Run in IntelliJ IDEA (recommended)

1. Install JDK 17 or newer.
2. Extract the ZIP and open the **resolve-desk-final** folder (not just the src folder).
3. Trust the project if prompted. Import the Maven project from `pom.xml` and wait for dependencies to finish downloading. Maven provides the SQLite JDBC driver.
4. Select a JDK. Open `src/Main.java` and run its main method.
5. The working directory must be the project root that contains `web/`.
6. Visit [http://127.0.0.1:8080](http://127.0.0.1:8080). Leave the Java process running.

When the SQLite JDBC driver is available, the application automatically uses the SQLite database `data-v2/resolve.db`. You can also specify `--sqlite` as a program argument to require this mode. The console displays the active storage mode. If the driver is not available, the app can run with local Properties files instead; use `--file` to force the file mode. Data from each mode is stored separately. The earlier version's data folder is not overwritten or migrated.

If port 8080 is occupied, stop the earlier server or set the VM option `-Dport=8081` and use that port.

## Demo accounts

All demo accounts use the local-only demo password **DemoDesk2026!**. Do not use these accounts or the demo password for a real service.

| Email | Role | Permissions |
| --- | --- | --- |
| admin@demo.local | Admin | View, create, edit, assign, delete and export all tickets |
| tech@demo.local | Technician (Alex Morgan) | View all tickets, claim unassigned tickets, update assigned tickets |
| employee@demo.local | Employee (Jamie Chen) | Create requests, view own tickets and add notes |

Additional demo technician accounts are `sam@demo.local` and `taylor@demo.local`. Registration always creates an employee account; it cannot grant administrative privileges. Accounts are persisted as salted PBKDF2-HMAC-SHA256 hashes (600,000 iterations). Sessions use random tokens in HttpOnly, SameSite=Strict cookies and expire after eight hours. Signing out invalidates the session. Login/registration attempts are rate-limited on the local server.

## Features

- Search and filter support tickets; view unassigned and overdue queues.
- Role-specific ticket permissions, enforced by the Java API.
- Employee registration and own-ticket access.
- Technician ticket claiming, status changes, and activity notes.
- Administrator-only CSV report export and deletion.
- Priority-based resolution deadlines and overdue displays.
- Status, priority, category and technician-workload charts.
- Dark mode saved in browser preferences.
- SQLite persistence via JDBC when Maven dependencies are available.
- A dependency-free file-storage mode supporting the same application features.

### Demo SLA policy

| Priority | Resolution deadline from creation |
| --- | --- |
| Urgent | 4 hours |
| High | 12 hours |
| Medium | 24 hours |
| Low | 72 hours |

Changing priority recalculates the deadline from the original creation time. Resolved requests are excluded from overdue alerts; waiting requests are still subject to the deadline. These are calendar hours and illustrative demo targets, not a business contract or background notification service.

## Architecture

Browser (HTML, CSS, JavaScript) -> Java HTTP server -> ticket/account repositories -> SQLite or local files.

- `src/Main.java`: HTTP routes, input validation, authorization.
- `src/Accounts.java`: account storage and password hashing.
- `src/Sessions.java`: session tokens, expiration and logout.
- `src/Ticket.java`: immutable ticket model, deadlines and history.
- `src/TicketStore.java`: synchronized ticket persistence.
- `src/SqliteStorage.java`: JDBC SQLite ticket and history repository.
- `src/Reports.java`: quoted CSV report with spreadsheet formula-injection mitigation.
- `src/HelpDeskTests.java`: integration and persistence tests.
- `web/`: browser interface.
- `examples/schema.sql`: SQLite schema.

## REST API

Endpoints accept URL-encoded forms and return JSON (except the CSV download). Authenticated requests carry the session cookie.

| Method | Route | Purpose |
| --- | --- | --- |
| GET | /api/health | Health check |
| POST | /api/login | Sign in |
| POST | /api/register | Register employee |
| POST | /api/logout | End session |
| GET | /api/me | Current user |
| GET / POST | /api/tickets | List authorized tickets or create |
| GET / PUT / DELETE | /api/tickets/{id} | Read, update, or delete (role rules apply) |
| POST | /api/tickets/{id}/notes | Add an authorized note |
| GET | /api/report.csv | Admin report export |

## Terminal setup

With Maven:

```bash
mvn compile exec:java -Dexec.mainClass=Main -Dexec.args=--sqlite
mvn compile exec:java -Dexec.mainClass=HelpDeskTests -Dexec.args=--sqlite
```

With only a JDK, use the file mode. In Windows PowerShell:

```powershell
javac -d out (Get-ChildItem src/*.java).FullName
java -cp out Main --file
java -cp out HelpDeskTests
```

The default file-mode test suite runs 54 checks against an actual loopback HTTP server, covering login, account isolation, access control, CRUD, session invalidation, CSV, SLA calculations and persistence. SQLite mode is included and its schema validated, but the JDBC runtime could not be tested in the build environment because the driver and Maven are unavailable there.

## Privacy and scope

This is a local, single-process learning project, not a production service. It binds to loopback only, has demo accounts with a shared published password, and does not implement HTTPS, password reset, email verification, enterprise identity, or real SLA notifications. Never expose it to the public internet or enter real customer or employee information. Do not commit `data-v2/`, private ticket data or account files to GitHub. For screenshots, use fictional tickets and the provided demo accounts.
