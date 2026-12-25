# LostLink notifications

## Events and preferences

| Type | Created when | Recipient |
| --- | --- | --- |
| MATCH | A scheduled scan finds a high-scoring lost/found pair | Both reporters |
| MESSAGE | A chat message is sent | The other participant |
| CLAIM | A claim is submitted or decided | Reporter or claimant |
| RESOLUTION | A report is marked resolved | Members who saved or claimed it |
| GENERAL | An event has no recognized prefix | The specified member |

Each event has a unique key. In-app alerts are stored in the database. Server-sent
events refresh the badge and open notification view. The badge also refreshes
every minute if the stream is unavailable.

Open **Alerts** to filter by type or unread status and mark alerts read.
The Dashboard contains email preferences. Email is off by default. Members
can enable it globally and choose event types. Turning a type off skips its
queued deliveries. Turning email on does not send older in-app alerts.

## Live email on Render

Use the [Resend API](https://resend.com/docs/api-reference/emails/send-email)
for a free Render web service. Render blocks outbound SMTP ports 25, 465 and
587 on free services. The API uses HTTPS instead. See
[Render's limits](https://render.com/docs/outbound-connections) and
[Resend pricing](https://resend.com/pricing) for current limits.

1. Create a Resend account and verify a sending domain in its dashboard.
2. Create an API key for sending email.
3. In the Render backend service's Environment settings, add
   `RESEND_API_KEY` with the key and `LOSTLINK_MAIL_FROM` with an address
   on the verified domain, such as `LostLink <notifications@your-domain.com>`.
4. Deploy the updated backend. The Dashboard should show that email delivery
   is configured. Enable email notifications for the member account.
5. Trigger a new notification from another account and check the recipient's
   inbox and Alerts delivery state. Check Resend's delivery logs if needed.
   The Dashboard also offers **Send test email to my account** once the
   backend reports a configured sender.

Keep the API key in the hosting environment. Do not put it in source files,
frontend code or chat. A verified sending domain is needed for general
delivery. Resend's test sender has recipient restrictions.

For a paid Render service or local SMTP, the existing Spring Mail option
remains available. Set `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`,
`SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` and
`LOSTLINK_MAIL_FROM` as required by the provider. If `RESEND_API_KEY` is
set, the Resend API takes precedence.

## Delivery lifecycle

New eligible notifications enter `PENDING`. A scheduled worker claims up to
25 and changes each to `SENDING` with a five-minute lease. Successful
provider acceptance becomes `SENT`. Failures become `RETRY` with increasing
delays, up to five attempts. After that the state is `FAILED` and the member
can request another attempt. Notifications without email consent are
`SKIPPED`. An interrupted send may be retried after the lease expires, so
email delivery can occasionally be duplicated.

The worker runs every minute while the backend is awake. A free Render
instance may sleep, delaying delivery. Email failures do not prevent in-app
alerts. Without a configured sender and provider, queued deliveries wait.
Event streams are held in the running backend process. Multiple backend
instances would need a shared event transport for immediate updates.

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
| POST | `/api/preferences/test-email` | Send a setup check to the signed-in member |
| GET | `/api/events` | Server-sent events stream |

The list accepts `unread=true`, `kind=MATCH`, `before=<id>` and
`limit=30`. The limit is capped at 100. Supported kinds are MATCH, MESSAGE,
CLAIM, RESOLUTION and GENERAL.

## Storage and verification

The `notifications` table stores the type, read state, delivery state, attempt
count, next attempt time and delivery time. `notification_preferences` stores
per-type email choices. Schema changes are additive. Older alerts are not
emailed retroactively.

Run `mvn test` from the project directory. Tests use an in-memory database and
mock mail delivery. Live delivery requires a configured provider and must be
verified after deployment.
