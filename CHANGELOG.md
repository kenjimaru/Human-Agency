# Changelog

## 0.2.0 — Development Order 002

- Added local task editing, deadlines, lifecycle, confirmed deletion, sorting and filtering.
- Added a reactive dashboard, Room schema export and database backup exclusions.
- Added task logic tests and Android repository, persistence and backup tests.

## 0.1.0 — Development Order 001

- Initialized the native Android build and local Git repository.
- Added the offline startup dashboard and its JVM test.
- Recorded the proposed architecture, requirements, build verification and device coverage.

## 0.3.0 — Development Order 004

Added offline activity timers and manual records, activity history, editable categories, optional evaluations, task associations, and daily time accounting. Database schema 2 preserves existing tasks.

## 0.4.0 — Development Order 005

Added offline daily planning with configurable priorities, protected time, prerequisite checking, explainable recommendations and durable plan revisions. Schema 3 preserves tasks, categories, history and active timers.

## Development Order 006A

Added continuous seven-day synthetic planning coverage and a regression for deadline fragments shorter than one minute. Planner v2 skips those fragments without consuming time available to other tasks.
