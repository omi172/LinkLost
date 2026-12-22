# LinkLost
Link https://linklost-backend.onrender.com

## Database

Local development uses the H2 file in `data/` by default. Set
`DATABASE_URL` to a PostgreSQL connection URL to use PostgreSQL instead.
Render's internal database URL can be used when the web service and database
are in the same region. Keep the URL in the hosting environment.

The application creates missing tables on startup. Existing H2 data is not
automatically copied to PostgreSQL.

Render Free PostgreSQL expires 30 days after creation. Upgrade or export the
data before expiration to keep it. See
https://render.com/docs/free for current limits.

## Community features

- **Matching** — Open a report and choose Find matches. Scores combine opposite
  report type, category, date, shared words and location. A scheduled job
  creates notifications for high-scoring matches across the 500 most recent
  active reports. Matches are suggestions and need human confirmation.
- **Photo comparison** — Choose Compare photos with AI to run CLIP image
  feature extraction in the browser. The bundled Transformers.js and ONNX
  runtime are local assets. The first use downloads model weights from
  [Hugging Face](https://huggingface.co/Xenova/clip-vit-base-patch32).
  Up to eight opposite-type reports are compared. Photos are processed in the
  browser and similarity is not proof of ownership.
- **Map and nearby search** — Add an approximate public pin while reporting an
  item. Open Map & nearby, select a point or request your current location,
  and choose a radius. OpenStreetMap provides the map tiles. Existing reports
  without coordinates do not appear on the map.
- **Claims** — Submit ownership details from a report. Reporters can review
  claims in Claims and accept or decline them.
- **Notifications and chat** — Alerts show new messages, claims and matches.
  Server-sent events update open chats and alerts. Chat also refreshes
  periodically when the event connection is unavailable.
- **Expiry** — Unresolved reports older than 90 days are archived by a
  scheduled job. They remain visible to their owners in My Reports.
- **Dashboard and moderation** — The community dashboard shows report totals.
  Members can flag reports. The operator dashboard is generated locally
  using the moderation console described below.
- **Interface** — Dark mode, responsive navigation, photo previews,
  keyboard focus indicators and reduced-motion support are included.

## Email delivery

See the [notification service guide](docs/notifications.md) for event types,
delivery states, API endpoints, preferences and retry behavior.

Email is optional and off for each member until they enable it on the
Dashboard. In the backend hosting environment, configure Spring Mail for your
SMTP provider and set `LOSTLINK_MAIL_FROM` to the sender address. Common
Spring environment variables are `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`,
`SPRING_MAIL_USERNAME` and `SPRING_MAIL_PASSWORD`. Store credentials in the
hosting environment. Without a mail sender and from address, in-app alerts
continue to work and no email is sent. The delivery job retries pending mail
once per minute while the service is running.

## Operator moderation

Stop the local web process before using the same H2 file. From the backend
directory, generate a local HTML dashboard with

```powershell
mvn spring-boot:run '-Dspring-boot.run.arguments=--spring.main.web-application-type=none --moderation-console=dashboard'
```

Open `moderation-dashboard.html`. It lists open flags and the report and flag
IDs. To archive a report or dismiss a flag, use the corresponding arguments
shown in the dashboard. For example

```powershell
mvn spring-boot:run '-Dspring-boot.run.arguments=--spring.main.web-application-type=none --moderation-console=archive --moderation-report-id=123'
mvn spring-boot:run '-Dspring-boot.run.arguments=--spring.main.web-application-type=none --moderation-console=dismiss --moderation-flag-id=123'
```

For PostgreSQL, run the console in a trusted environment with access to the
same database via `DATABASE_URL`. The generated dashboard is a snapshot.
Archive and dismiss actions change the connected database.

## Run and test

Use Java 17 or newer and Maven. From this directory, run `mvn spring-boot:run`
and open http://localhost:8080. For tests, run `mvn test` and
`node --test tests/matching.test.cjs`. Java tests use isolated in-memory H2
databases. The browser photo model and map tiles require an internet connection.

## Bundled libraries

Leaflet 1.9.4 is distributed under its included license. Transformers.js
3.8.1 and ONNX Runtime are bundled under `static/vendor/transformers` with
their licenses. Model weights are downloaded only when comparison is requested.

## Current limitations

Login sessions remain tied to the running backend process. Members may need
to sign in again after a restart. The moderation dashboard is an operator
snapshot with command-line actions. It is not a hosted admin panel. Mail
delivery needs a configured SMTP service. Scheduled jobs run while the
backend is awake, so free-hosting sleep can delay them.
