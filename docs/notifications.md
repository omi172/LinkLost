# LostLink notification service

## Events

| Type | Created when | Recipient |
| --- | --- | --- |
| MATCH | A scheduled scan finds a high-scoring lost/found pair | Both reporters |
| MESSAGE | A chat message is sent | The other participant |
| CLAIM | A claim is submitted or decided | Reporter or claimant |
| RESOLUTION | A report is marked resolved | Members who saved or claimed it |
| GENERAL | A future event has no recognized prefix | The specified member |

Each event has a unique key. Repeated matching scans do not create duplicate
alerts. In-app notifications are stored in the database. Server-sent events
refresh the alert badge and open notification view. The badge also refreshes
every minute if the event stream is unavailable.

## User experience

Open **Alerts** to filter by type or unread status, move between pages, mark
individual notifications read, or mark all read. Opening a report from an alert
also marks that alert read. The Dashboard contains email preferences.
Email is off by default. Members can enable it globally and choose event types.
Turning a type off skips its queued deliveries. Turning email on does not send
older in-app alerts.

## Delivery lifecycle

New eligible notifications enter `PENDING`. A scheduled worker claims a batch
of up to 25 and changes each to `SENDING` with a five-minute lease. Successful
delivery becomes `SENT`. Temporary failures become `RETRY` with increasing
delays, up to five attempts. After that the state is `FAILED` and the member
can request another attempt. Notifications without email consent are
`SKIPPED`. An interrupted send may be retried after the lease expires, so
email delivery can occasionally be duplicated.

The worker runs every minute while the backend is awake. Email failures do not
prevent in-app alerts. A free Render instance may sleep, delaying both matching
and delivery. Event streams are held in the running backend process. Multiple
backend instances would need a shared event transport for immediate updates
across instances.

## Email setup

Configure Spring Mail in the backend environment using your SMTP provider's
settings. Common variable names are `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`,
`SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` and
`LOSTLINK_MAIL_FROM`. Keep provider credentials in the hosting environment.
Set any additional provider-required mail properties in that environment.
Without a configured mail sender and from address, no email is sent and queued
deliveries wait. The Dashboard displays whether a sender is configured.

## API

All notification endpoints use the existing signed-in member session.

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/notifications` | List newest first |
| GET | `/api/notifications/summary` | Unread count |
| POST | `/api/notifications/{id}/read` | Mark one read |
| POST | `/api/notifications/read` | Mark all read |
| POST | `/api/notifications/{id}/retry-email` | Requeue a failed email |
| GET | `/api/preferences` | Read email settings and availability |
| POST | `/api/preferences` | Save email settings |
| GET | `/api/events` | Server-sent events stream |

The list accepts `unread=true`, `kind=MATCH`, `before=<id>` and
`limit=30`. The limit is capped at 100. Supported kinds are MATCH, MESSAGE,
CLAIM, RESOLUTION and GENERAL.

Example preferences body

```json
{
  "emailNotifications": true,
  "types": {
    "MATCH": true,
    "MESSAGE": true,
    "CLAIM": false,
    "RESOLUTION": true,
    "GENERAL": true
  }
}
```

## Storage and verification

The `notifications` table stores the type, read state, delivery state, attempt
count, next attempt time and delivery time. `notification_preferences` stores
per-type email choices. Schema changes are additive. Existing alerts are
classified by their event key and older unsent alerts are not emailed
retroactively.

Run `mvn test` from the project directory. Tests cover preferences, deduplication,
pagination, read state, retry exhaustion and successful requeue using an
in-memory database and a mock mail sender. Live SMTP delivery requires a
configured provider and has not been verified by those tests.
