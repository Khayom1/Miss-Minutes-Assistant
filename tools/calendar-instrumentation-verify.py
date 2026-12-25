"""Require the actual expected instrumented tests; never treat absent/partial XML as success."""
import pathlib
import sys
import xml.etree.ElementTree as ET

CALENDAR = "com.khayom1.missminutes.device.CalendarOutcomeAndroidTest"
EXPECTED = {
    "noWritableCalendarIsFailed", "nullEventIsFailed",
    "reminderFailureWithCleanupIsFailed", "reminderFailureWithIncompleteCleanupIsFailed",
    "syntheticReminderSuccessIsSucceeded", "confirmationDeniedDoesNotTouchGateway",
    "consentDeniedDoesNotTouchGateway", "accessDeniedDoesNotTouchGateway",
    "deviceAuthorizationDeniedDoesNotTouchGateway", "pluginAuditDeniedDoesNotTouchGateway",
    "malformedArgumentsDoNotTouchGateway", "deviceInfoDoesNotTouchCalendarGateway",
}
def verify(scope, root):
    if scope not in {"focused", "compose-overlay"}:
        raise ValueError("Unknown diagnostic scope")
    reports = sorted(pathlib.Path(root).rglob("TEST-*.xml"))
    cases = [case for report in reports for case in ET.parse(report).getroot().iter("testcase")]
    names = [(case.get("classname"), case.get("name")) for case in cases]
    failure = [
        (case.get("classname"), case.get("name"), tag)
        for case in cases for tag in ("failure", "error", "skipped")
        if case.find(tag) is not None
    ]
    missing = {(CALENDAR, name) for name in EXPECTED} - set(names)
    required = 12 if scope == "focused" else 130
    print(f"{scope}: {len(reports)} reports, {len(cases)} executed cases; failed/skipped={failure}; missing calendar cases={sorted(missing)}")
    if len(cases) != required or len(set(names)) != required or missing or failure or any(not a or not b for a,b in names):
        raise SystemExit("Incomplete, duplicated, unexpected, failed or skipped instrumentation evidence")
if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("usage: calendar-instrumentation-verify.py SCOPE REPORT_ROOT")
    verify(sys.argv[1], sys.argv[2])
