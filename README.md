# Task Reminder backend

Spring Boot 4.2 (compiled for Java 17), MariaDB 10.11 through the MySQL driver, Flyway. Port 8084.
Sign-in is the shared Eternivity `access_token` cookie, validated with the common `jwt.secret`.

## Data

| Table | Holds |
|---|---|
| `users` | one row per Eternivity account that has visited (email for the morning email) |
| `user_preferences` | time zone (from the browser), morning email on or off, its time (09:00) |
| `tasks` | title, notes, priority, status, due time |
| `task_reminders` | any number of reminder times per task (10 at most), each dismissed on its own |
| `email_digests` | one row per user per local day; its unique key stops a second morning email |

All times are stored in UTC and shown in the user's zone.

## API (all need sign-in except health)

| Method | Path | |
|---|---|---|
| GET | `/api/health` | public |
| POST | `/api/user` | `{email, timeZone?}`, records the visit |
| GET, PUT | `/api/v1/preferences` | `{timeZone?, dailyDigest?, digestTime?}`; fields left out stay |
| GET | `/api/v1/tasks?status=OPEN\|DONE` | own tasks; open by due date, undated last |
| POST | `/api/v1/tasks` | `{title, notes?, priority?, dueAt?, reminders?: [instant]}` (ISO-8601 instants) |
| GET, PUT, DELETE | `/api/v1/tasks/{id}` | PUT replaces the reminder list; unchanged times stay dismissed |
| POST | `/api/v1/tasks/{id}/complete`, `/reopen` | |
| GET | `/api/v1/reminders/due` | reminders whose time has passed, not dismissed, on open tasks |
| POST | `/api/v1/reminders/{id}/dismiss` | |

## Morning email

`DailyDigestScheduler` runs every 5 minutes. For each user with the email on, once their local time passes the
digest time (09:00), it sends one email listing open tasks: overdue, due today, coming up, no due date. Days with
nothing open send nothing. A missed morning is still sent within 3 hours, never later. Failed sends are retried
3 times. Mail goes through Spring Mail with the Gmail SMTP settings Expense Tracker uses; without `spring.mail.host`
(local runs) the job only logs a warning.

## Run

```
mvn verify                                             # tests on a throwaway MariaDB
mvn spring-boot:run -Dspring-boot.run.profiles=local   # needs application-local-secrets.yml
mvn spring-boot:test-run                               # on a throwaway database, no secrets needed
```

Production reads `db_url_taskreminder`, `db_username`, `db_password`, `jwt_secret`, `mail_username` and
`mail_password` from the server's settings and secrets. Pushes to `main` are tested and built on GitHub, then
installed on the production server, which goes back to the previous release if the new one does not start. Pushes to
`develop` go to the test server.
