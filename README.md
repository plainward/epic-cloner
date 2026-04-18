# Epic Cloner for Jira

[![License: Apache 2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](https://opensource.org/licenses/Apache-2.0)
[![Jira](https://img.shields.io/badge/Jira-9.x%20%7C%20DC-0052CC.svg)](https://www.atlassian.com/software/jira)

Clone Jira Epics with all child issues, preserving statuses, custom fields, comments, attachments, and issue links.

**Platforms:** Jira Server, Jira Data Center

## Features

- Clone an Epic with all child issues and subtasks
- Copy issue links between cloned issues (blocks, relates to, duplicates, etc.)
- Preserve original statuses — any status, no workflow mapping needed
- Copy comments with original timestamps
- Copy attachments (supports any storage backend including S3)
- Copy custom fields with admin-configurable exclusion list
- Clone to a different project
- Find & Replace in issue summaries
- Optional `[Clone]` prefix
- Real-time progress reporting during cloning
- Pause dialog when custom fields fail — user decides to continue or cancel
- Admin settings page with default clone options
- Async operation for large epics (background thread + status polling)
- Select2 AJAX search for epics
- XSRF protection on all state-changing operations

## Access Control

Available to:
- **Jira Administrators** (global ADMINISTER permission)
- **Members of `bulk-change-users` group**

## Admin Settings

Navigate to **Jira Administration > Epic Cloner > Settings** to configure:
- Default clone options (comments, attachments, status transition)
- Excluded custom fields (multi-select picker from available fields)

## URLs

| URL | Description |
|-----|-------------|
| `/plugins/servlet/epic-cloner` | Epic Cloner UI |
| `/plugins/servlet/epic-cloner-admin` | Admin Settings |

## REST API

| Endpoint | Method | Description |
|----------|--------|-------------|
| `/rest/epic-cloner/1.0/clone` | POST | Clone epic (async, returns taskId) |
| `/rest/epic-cloner/1.0/clone/status/{taskId}` | GET | Poll clone status with progress |
| `/rest/epic-cloner/1.0/clone/decision/{taskId}` | POST | Submit pause decision (continue/cancel) |
| `/rest/epic-cloner/1.0/clone/epic/{epicKey}` | GET | Get epic info with children |
| `/rest/epic-cloner/1.0/clone/search?query=` | GET | Search epics (Select2) |
| `/rest/epic-cloner/1.0/admin/settings` | GET | Get admin settings |

## Requirements

- Jira Server 9.x or Jira Data Center 9.x+ (tested on 9.12.30)
- Java 8+

## Installation

Download `epic-cloner-{version}.jar` from [Releases](https://github.com/plainward/epic-cloner/releases) and upload it via **Jira Admin > Manage apps > Upload app**.

## Build

Requires:
- JDK 8 or higher
- Maven 3.6+ (or the Atlassian Plugin SDK, which bundles Maven)

```bash
export JAVA_HOME=/path/to/jdk
mvn package -DskipTests
```

Output: `target/epic-cloner-{version}.jar`

### Local deploy (optional)

To automatically upload the built JAR to a running Jira instance (via UPM REST), activate the `local-deploy` profile and pass credentials as `-D` flags:

```bash
mvn package -DskipTests -Plocal-deploy \
  -Djira.deploy.url=http://localhost:2990 \
  -Djira.deploy.username=admin \
  -Djira.deploy.password=admin
```

## Architecture

### Entry Points

- **Servlet:** `EpicClonerServlet` at `/plugins/servlet/epic-cloner`
- **Admin Servlet:** `AdminConfigServlet` at `/plugins/servlet/epic-cloner-admin`
- **REST:** `EpicClonerResource` at `/rest/epic-cloner/1.0/clone/*`
- **Admin REST:** `AdminConfigResource` at `/rest/epic-cloner/1.0/admin/*`

### Services

- `EpicClonerService` — core clone logic
- `EpicClonerConfigService` — admin settings via SAL `PluginSettings`

### Clone Strategy

`EpicClonerService` clones an epic with all child issues, preserving original summary, description, priority, labels, custom fields, dates, statuses, comments, attachments and issue links.

**Issue creation (DC-compatible fallback):**
1. **Primary:** `IssueManager.createIssueObject()` — DC-safe (cluster-aware `WorkflowStore`, DB-level counter locking)
2. **Fallback:** OfBiz direct creation — for workflows with validators from unlicensed plugins (e.g. JSU)

**Status setting:** Direct `OSCurrentStep.stepId` update + `Issue.status` update via OfBiz, then reindex — same pattern as Jira's own `ExternalUtils.setCurrentWorkflowStep()` used during Project Import.

**Performance:** `ImportUtils` flags (`setIndexIssues=false`, `setEnableNotifications=false`, `setSubvertSecurityScheme=true`) during clone, bulk reindex in `finally` block.

### Resources

- Templates: `src/main/resources/vm/epic-cloner.vm`, `vm/admin-config.vm`
- JavaScript: `src/main/resources/js/epic-cloner.js`, `js/admin-config.js`
- CSS: `src/main/resources/css/epic-cloner.css`
- Plugin descriptor: `src/main/resources/atlassian-plugin.xml`
- i18n: `src/main/resources/epic-cloner.properties`

## Development

### Running a local Jira for development

The Atlassian Plugin SDK provides a ready-to-use Jira instance with hot-reload:

```bash
atlas-run --product jira --version 9.12.30
```

This starts Jira on `http://localhost:2990/jira` and installs the plugin from the current directory.

Alternatively, use a Docker-based Jira and upload the built JAR via UPM.

### Smoke test

A bash-based end-to-end smoke test is included in `test-epic-cloner.sh`. It clones a given epic against a running Jira instance and asserts that the clone succeeded and all children were cloned.

```bash
JIRA_BASE_URL=http://localhost \
JIRA_AUTH=user:password \
EPIC_KEY=PROJ-123 \
  ./test-epic-cloner.sh
```

## Contributing

Contributions are welcome. See [CONTRIBUTING.md](CONTRIBUTING.md) for the PR workflow, code style guidelines and how to test changes.

Please read the [Code of Conduct](CODE_OF_CONDUCT.md) before participating.

## Security

To report a security vulnerability, please follow the process described in [SECURITY.md](SECURITY.md). Do not open public GitHub issues for security problems.

## License

Licensed under the [Apache License, Version 2.0](LICENSE).
