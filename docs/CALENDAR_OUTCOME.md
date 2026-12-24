# Calendar reminder outcome accuracy (development candidate)

The device-tool host returns a typed success/failure outcome for reminder creation. A writable calendar unavailable, an event that cannot be inserted, or a reminder that fails to be inserted is a failed action even when a diagnostic string is returned. Where a reminder fails after event creation, the existing single cleanup attempt is unchanged; if cleanup fails, the diagnostic warns that an incomplete event may remain. The device and plugin audit outcomes reflect the typed result rather than interpreting any returned text as success.

Permission, access, consent, confirmation, execution-budget and audit requirements remain unchanged. No automatic retry or additional capability is introduced. Existing string-returning host/writer entry points remain compatible.

Local Kotlin acceptance with synthetic gateway and actual plugin/host/engine code passed twelve scenarios. The Android instrumentation fixture injects the same fake gateway and does not grant calendar permissions, access real events, launch an intent or call a live service. Native execution of the new fixture is pending. No real reminder delivery or production deployment is claimed.
