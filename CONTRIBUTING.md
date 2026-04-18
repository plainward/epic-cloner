# Contributing to Epic Cloner

Thank you for your interest in contributing. This document describes how to propose changes, report bugs, and submit pull requests.

## Code of Conduct

This project adheres to the [Contributor Covenant Code of Conduct](CODE_OF_CONDUCT.md). By participating, you agree to uphold its terms.

## Reporting bugs

Before opening a bug report, please search [existing issues](https://github.com/plainward/epic-cloner/issues) to avoid duplicates.

When filing a new bug, please use the bug report template and include:

- Jira version and edition (Server / Data Center)
- Plugin version
- Clear reproduction steps
- Expected vs. actual behavior
- Relevant log excerpts from `atlassian-jira.log` (redact any sensitive data)

## Suggesting features

Feature requests are welcome. Use the feature request template and describe:

- The problem you are trying to solve
- Your proposed solution
- Alternatives you have considered

## Security issues

**Do not file public issues for security vulnerabilities.** See [SECURITY.md](SECURITY.md) for the responsible disclosure process.

## Pull requests

### Workflow

1. Fork the repository and create a branch from `main`:
   ```bash
   git checkout -b feature/my-change
   ```
2. Make your changes following the coding style below.
3. Build and test locally (see [Building](#building) and [Testing](#testing)).
4. Commit using clear, descriptive messages.
5. Open a PR against `main` using the PR template.

### Coding style

- **Java:** 4-space indent, follow conventions already present in the codebase. Keep changes minimal and focused.
- **Avoid unrelated refactoring** in feature PRs. Submit refactors as separate PRs.
- **No new dependencies** without prior discussion in an issue.
- **Preserve DC compatibility** — any changes to issue creation, status setting, or indexing must keep working on Jira Data Center. See the Architecture section in [README.md](README.md).
- **i18n:** prefer externalizing user-facing strings to `src/main/resources/epic-cloner.properties`. Some strings in JavaScript and REST responses remain hardcoded today — new strings in Velocity templates should always use `$i18n.getText(...)`, and externalizing existing hardcoded strings is a welcome cleanup.

### Commit messages

Use present-tense, imperative mood:

```
Add excluded fields admin setting

Wire the admin-configured excluded field list into EpicClonerService
so users can skip problematic custom fields without code changes.
```

### PR scope

Keep PRs focused and reviewable. Large changes are easier to review when split into logical, independently-mergeable commits or separate PRs.

## Building

Requires JDK 8+ and Maven 3.6+ (or the Atlassian Plugin SDK).

```bash
export JAVA_HOME=/path/to/jdk
mvn package -DskipTests
```

Output: `target/epic-cloner-{version}.jar`

## Testing

### Unit tests

```bash
mvn test
```

### Manual testing

1. Install the built JAR on a local Jira (upload via UPM or `atlas-run`).
2. Create a test epic with a few child issues and subtasks.
3. Verify clone result: statuses, custom fields, comments, attachments, and issue links are preserved.
4. Test clone to a different project.
5. Test the admin settings page.

### Smoke test

The `test-epic-cloner.sh` script runs an end-to-end smoke test against a live Jira instance.

```bash
JIRA_BASE_URL=http://localhost \
JIRA_AUTH=user:password \
EPIC_KEY=PROJ-123 \
  ./test-epic-cloner.sh
```

Requires:
- Running Jira with the plugin installed
- A user with access to Epic Cloner (admin or `bulk-change-users` group)
- A test epic (`EPIC_KEY`) with at least one child issue

## Review process

- The maintainers will review your PR within a reasonable time frame.
- Expect comments and requested changes — this is normal.
- Be patient: this is an OSS project maintained in spare time.

## License

By contributing, you agree that your contributions will be licensed under the [Apache License 2.0](LICENSE), the same license as the project.
