# Pickup reminders

When a pickup request is accepted, LostLink checks accepted appointments
every minute and creates in-app reminders for both participants around 24
hours and 1 hour before the scheduled time. Reminder events pass through the
existing notification system, so each member's email notification preference
also applies when email delivery is configured.

Cancelled, declined and completed pickups do not receive reminders. A unique
pickup and reminder-type key prevents the same reminder from being created
twice. The worker runs while the backend is awake, so a sleeping free hosting
instance can delay reminders until it resumes.
