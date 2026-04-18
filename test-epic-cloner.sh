#!/bin/bash
#
# Epic Cloner — Smoke Test
#
# End-to-end smoke test that clones an epic and verifies the clone
# completed successfully, all children were cloned, and the clone's
# set of child statuses matches the original.
#
# Usage:
#   JIRA_AUTH=user:password EPIC_KEY=PROJ-123 ./test-epic-cloner.sh
#
# Environment variables:
#   JIRA_BASE_URL  Base URL of the Jira instance (default: http://localhost)
#   JIRA_AUTH      user:password for Basic auth (required)
#   EPIC_KEY       Key of a test epic with children to clone (required)
#
# Requirements:
#   - Jira with Epic Cloner plugin installed
#   - A user with access to Epic Cloner (admin or bulk-change-users group)
#   - An epic identified by $EPIC_KEY with at least one child issue
#
# Exit codes:
#   0  all assertions passed
#   1  a clone request failed or an assertion failed
#   2  missing required env variable

set -u

BASE_URL="${JIRA_BASE_URL:-http://localhost}"
API_URL="${BASE_URL}/rest/epic-cloner/1.0/clone"
JIRA_API="${BASE_URL}/rest/api/2"
AUTH="${JIRA_AUTH:?Set JIRA_AUTH=username:password}"
EPIC_KEY="${EPIC_KEY:?Set EPIC_KEY=<epic issue key>}"

# Colors
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m'

pass() { echo -e "${GREEN}[PASS]${NC} $1"; }
fail() { echo -e "${RED}[FAIL]${NC} $1"; exit 1; }
info() { echo -e "${YELLOW}[INFO]${NC} $1"; }

require_bin() {
    command -v "$1" >/dev/null 2>&1 || fail "Required binary not found: $1"
}

require_bin curl
require_bin python3

# Count children of an epic via JQL: issues where Epic Link = epicKey
get_children_count() {
    local epic="$1"
    local jql="%22Epic%20Link%22%3D${epic}"
    curl -s -u "$AUTH" "${JIRA_API}/search?jql=${jql}&maxResults=0" | \
        python3 -c "import json,sys; print(json.load(sys.stdin).get('total',0))" 2>/dev/null
}

# Return a sorted, newline-separated list of distinct child statuses for an epic.
get_children_statuses() {
    local epic="$1"
    local jql="%22Epic%20Link%22%3D${epic}"
    curl -s -u "$AUTH" "${JIRA_API}/search?jql=${jql}&maxResults=1000&fields=status" | \
        python3 -c "
import json, sys
d = json.load(sys.stdin)
statuses = sorted({i['fields']['status']['name'] for i in d.get('issues', [])})
print('\n'.join(statuses))
" 2>/dev/null
}

# Submit a clone and poll status until done. Prints final JSON on stdout.
clone_epic() {
    local epic="$1"
    local body
    body=$(printf '{"epicKey":"%s","copyComments":false,"copyAttachments":false,"transitionToOriginalStatus":true,"addClonePrefix":true}' "$epic")

    local response
    response=$(curl -s -u "$AUTH" -X POST \
        -H "Content-Type: application/json" \
        -H "X-Atlassian-Token: no-check" \
        -d "$body" \
        "${API_URL}")

    local task_id
    task_id=$(echo "$response" | python3 -c "import json,sys; print(json.load(sys.stdin).get('taskId',''))" 2>/dev/null)

    if [ -z "$task_id" ]; then
        echo "$response"
        return 1
    fi

    # Poll /status/{taskId}. The endpoint returns JSON with a "status" field:
    #   "running" — still cloning; includes completed/total/currentKey progress
    #   "paused"  — waiting for a user decision (custom field failed); this smoke
    #               test does not drive the UI, so treat as failure
    #   "done"    — finished; the full EpicCloneResult is in the "result" field
    # Poll up to 120s.
    local attempts=0
    while [ $attempts -lt 60 ]; do
        sleep 2
        local status_body
        status_body=$(curl -s -u "$AUTH" "${API_URL}/status/${task_id}")
        local state
        state=$(echo "$status_body" | python3 -c "import json,sys; print(json.load(sys.stdin).get('status',''))" 2>/dev/null)
        case "$state" in
            done)
                echo "$status_body"
                return 0
                ;;
            paused)
                echo "$status_body"
                return 2
                ;;
        esac
        attempts=$((attempts + 1))
    done

    echo "$status_body"
    return 1
}

# ─────────────────────────────────────────────────────────

info "Target Jira: $BASE_URL"
info "Test epic:   $EPIC_KEY"

orig_children=$(get_children_count "$EPIC_KEY")
if [ -z "$orig_children" ] || [ "$orig_children" = "0" ]; then
    fail "Epic $EPIC_KEY has 0 children or was not found. Use an epic with at least one child."
fi
info "Original epic has $orig_children children"

orig_statuses=$(get_children_statuses "$EPIC_KEY")
info "Original statuses: $(echo "$orig_statuses" | tr '\n' ',' | sed 's/,$//')"

info "Cloning $EPIC_KEY…"
result=$(clone_epic "$EPIC_KEY")
rc=$?
if [ "$rc" = "2" ]; then
    fail "Clone paused awaiting user decision (a custom field copy failed). This smoke test does not drive the pause dialog."
elif [ "$rc" != "0" ]; then
    fail "Clone did not finish within the timeout. Last response: $result"
fi

success=$(echo "$result" | python3 -c "import json,sys; d=json.load(sys.stdin).get('result',{}); print(d.get('success',False))" 2>/dev/null)
cloned_epic=$(echo "$result" | python3 -c "import json,sys; d=json.load(sys.stdin).get('result',{}); print(d.get('clonedEpicKey',''))" 2>/dev/null)
cloned_issues=$(echo "$result" | python3 -c "import json,sys; d=json.load(sys.stdin).get('result',{}); print(len(d.get('clonedIssueKeys',[])))" 2>/dev/null)

[ "$success" = "True" ] || fail "Clone did not report success. Response: $result"
[ -n "$cloned_epic" ] || fail "Clone did not return clonedEpicKey"
pass "Clone completed: $cloned_epic"

[ "$cloned_issues" = "$orig_children" ] \
    || fail "Children count mismatch: original=$orig_children, clone=$cloned_issues"
pass "Children count matches: $cloned_issues"

sleep 2
clone_children=$(get_children_count "$cloned_epic")
[ "$clone_children" = "$orig_children" ] \
    || fail "JQL children mismatch: original=$orig_children, clone=$clone_children"
pass "JQL children count matches: $clone_children"

clone_statuses=$(get_children_statuses "$cloned_epic")
[ "$clone_statuses" = "$orig_statuses" ] \
    || fail "Child statuses differ.
Original: $(echo "$orig_statuses" | tr '\n' ',' | sed 's/,$//')
Clone:    $(echo "$clone_statuses" | tr '\n' ',' | sed 's/,$//')"
pass "Child statuses preserved"

echo
echo -e "${GREEN}All smoke tests passed.${NC}"
