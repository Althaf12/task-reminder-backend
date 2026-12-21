# Task Reminder backend

Spring Boot 4.2 (compiled for Java 17), MariaDB 10.11 through the MySQL driver, Flyway. Port 8084.
Sign-in is the shared Eternivity `access_token` cookie, validated with the common `jwt.secret`.

## API (all need sign-in except health)

| Method | Path | |
|---|---|---|
| GET | `/api/health` | public |
| POST | `/api/user` | `{email}`, records the visit |
| GET | `/api/v1/tasks?status=OPEN\|DONE` | own tasks; open by due date, undated last |
| POST | `/api/v1/tasks` | `{title, notes?, priority?, dueAt?, remindAt?}` (times are ISO-8601 instants) |
| GET, PUT, DELETE | `/api/v1/tasks/{id}` | |
| POST | `/api/v1/tasks/{id}/complete`, `/reopen` | |
| GET | `/api/v1/reminders/due` | open tasks whose reminder time has passed, not dismissed |
| POST | `/api/v1/tasks/{id}/dismiss-reminder` | a new `remindAt` brings the reminder back |

Times are stored in UTC.

## Run

```
mvn verify                                             # tests on a throwaway MariaDB
mvn spring-boot:run -Dspring-boot.run.profiles=local   # needs application-local-secrets.yml and the task_reminder database
mvn spring-boot:test-run                               # on a throwaway database, no secrets needed
```

Production reads `db_url_taskreminder`, `db_username`, `db_password` and `jwt_secret` from HashiCorp
Vault (`secret/eternivity/auth`). Flyway creates the tables in an empty `task_reminder` database.
