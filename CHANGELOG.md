# Changelog

All notable changes to Epic Cloner for Jira will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.0] — 2026-04-18

Initial open source release.

### Features

- Clone an Epic with all child issues and subtasks
- Copy issue links (blocks, relates to, duplicates, etc.) between cloned issues
- Preserve original statuses without workflow mapping
- Copy comments with original timestamps
- Copy attachments (supports any storage backend including S3)
- Copy custom fields with admin-configurable exclusion list (Select2 multi-select picker)
- Clone to a different project
- Find & Replace in issue summaries
- Optional `[Clone]` prefix
- Real-time progress reporting during cloning
- Pause dialog when custom fields fail — user decides to continue or cancel
- Async operation with background thread and status polling
- Select2 AJAX search for epics

### Administration

- Admin settings page at Jira Administration > Epic Cloner > Settings
- Excluded custom fields picker loaded from Jira REST API
- Access control: Jira Administrators or `bulk-change-users` group members

### Security

- XSRF protection on all state-changing operations

### Compatibility

- Jira Server and Jira Data Center (tested on 9.12.30)
- DC-compatible clone: cluster-aware issue creation via `IssueManager`, bulk reindex via `ImportUtils`
- In-memory task tracking relies on sticky sessions (standard Jira DC requirement)
