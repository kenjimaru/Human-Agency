# Dedicated dashboard mode

## Purpose

Dedicated dashboard mode provides a large, simplified foreground view for a tablet or other expanded Android window. It emphasizes the objective, live timer, planning state and nearby actions.

## Layout selection

Layouts are selected from available Compose window width:

- Compact: less than 600 dp
- Medium: 600 to 839 dp
- Expanded: 840 dp and above

The app uses a navigation bar in compact mode and a navigation rail in medium and expanded mode. Expanded command-center presentation coordinates execution, schedule and operational intelligence panels. Medium presentation uses two panels.

## Entry and exit

Dedicated dashboard mode is disabled by default. When enabled in Settings, an "Enter dedicated dashboard" control is available. Exit is always available in the dashboard and ordinary Android Back exits the mode.

## Screen awake

Keep-screen-awake is disabled by default. If enabled, the app applies `FLAG_KEEP_SCREEN_ON` only while dedicated dashboard mode is resumed. It is cleared on pause, exit and disposal. It does not change device-wide timeout settings, brightness or lock behavior.

## Privacy

Simplified display replaces task and plan titles with "Private objective" while retaining timer and planning status. Intervention-history notes are not shown in the dedicated dashboard.

## Battery and wear

Keep-screen-awake can increase battery consumption and display burn-in or wear risk. The owner should disable it when the dashboard is not actively observed.

## State and limitations

Dedicated dashboard uses the existing task, timer, plan and command-center state. It does not synchronize another installation or device. Each installation reflects only its own local database. The current implementation has no foreground service or kiosk/lock-screen bypass.
