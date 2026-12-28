# Pickup location sharing

Either participant in an accepted pickup can start sharing from the Dashboard.
The browser asks for location permission when sharing starts. The page updates
the member's location about every 20 seconds while open. The other participant
can view the latest point on OpenStreetMap. Either member can stop sharing.

Each update expires after 30 minutes, and the server returns the other
participant's active location only to members of that pickup. Location sharing
is unavailable after a pickup is declined, cancelled or completed. If the
sharing page closes, updates stop and the last point expires automatically.
