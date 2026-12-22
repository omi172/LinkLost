# Nearby alerts

Signed-in members can open the Dashboard and save a location, radius from
1 to 50 km, category and report type. The location button requests browser
location only when clicked. Coordinates can also be entered manually.
Turn off nearby alerts from the same panel.

New reports with map coordinates generate in-app alerts for matching members
within the selected radius. The reporter receives no alert for their own
report. Reports without coordinates do not trigger nearby alerts. Existing
reports do not trigger alerts retroactively. Email follows the member's
notification preferences and the server's configured email provider.

The settings are stored in the additive `nearby_alerts` table. The API is
`GET /api/nearby-alerts` and `POST /api/nearby-alerts`. Send
`{"enabled":false}` to disable the subscription.
