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
