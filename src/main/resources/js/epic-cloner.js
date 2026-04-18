// Epic Cloner JavaScript

var REST_URL_EPIC_INFO = AJS.contextPath() + "/rest/epic-cloner/1.0/clone/epic/";
var REST_URL_CLONE = AJS.contextPath() + "/rest/epic-cloner/1.0/clone";
var REST_URL_CLONE_STATUS = AJS.contextPath() + "/rest/epic-cloner/1.0/clone/status/";
var REST_URL_SEARCH = AJS.contextPath() + "/rest/epic-cloner/1.0/clone/search";
var REST_URL_DECISION = AJS.contextPath() + "/rest/epic-cloner/1.0/clone/decision/";
var REST_URL_SETTINGS = AJS.contextPath() + "/rest/epic-cloner/1.0/admin/settings";

var REST_URL_PROJECTS = AJS.contextPath() + "/rest/api/2/project";

// State
var currentEpicInfo = null;
var currentCloneTaskId = null;

var showFlag = function(message, type, close) {
    require(['aui/flag'], function(flag) {
        flag({
            type: type,
            close: close,
            body: message
        });
    });
};

function escapeHtml(text) {
    if (!text) return '';
    var div = document.createElement('div');
    div.appendChild(document.createTextNode(text));
    return div.innerHTML;
}

function loadEpicInfo(epicKey) {
    var $loadError = AJS.$('#load-error');
    var $infoSection = AJS.$('#epic-info-section');

    $loadError.hide();
    $infoSection.hide();

    AJS.$.ajax({
        url: REST_URL_EPIC_INFO + encodeURIComponent(epicKey),
        type: 'GET',
        dataType: 'json',
        success: function(epicResponse) {
            if (!epicResponse.success) {
                $loadError.text(epicResponse.error || 'Failed to load epic').show();
                $infoSection.show();
                return;
            }

            currentEpicInfo = epicResponse;
            renderEpicInfo(epicResponse);
            $infoSection.show();
        },
        error: function(xhr, status, error) {
            var errorMsg = 'Failed to load epic: ' + error;
            if (xhr.responseText) {
                try {
                    var resp = JSON.parse(xhr.responseText);
                    if (resp.error) errorMsg = resp.error;
                } catch(e) {}
            }
            $loadError.text(errorMsg).show();
            $infoSection.show();
        }
    });
}

function renderEpicInfo(info) {
    // Epic info header
    AJS.$('#epic-link').attr('href', AJS.contextPath() + '/browse/' + info.epicKey).text(info.epicKey);
    AJS.$('#epic-summary').text(info.epicSummary);
    AJS.$('#epic-project').text(info.projectKey + ' - ' + info.projectName);
    AJS.$('#epic-status').text(info.epicStatus);
    AJS.$('#epic-comments-count').text(info.commentsCount);
    AJS.$('#epic-attachments-count').text(info.attachmentsCount);

    // Issues count badge
    AJS.$('#issues-count-badge').text(info.totalIssues);

    // Render issues table
    var $tbody = AJS.$('#issues-body');
    $tbody.empty();

    if (!info.issues || info.issues.length === 0) {
        $tbody.append('<tr><td colspan="8" style="text-align:center; color:#707070;">No child issues found</td></tr>');
    } else {
        for (var i = 0; i < info.issues.length; i++) {
            var issue = info.issues[i];
            var row = '<tr>' +
                '<td><a href="' + AJS.contextPath() + '/browse/' + issue.key + '" target="_blank">' + issue.key + '</a></td>' +
                '<td>' + escapeHtml(issue.summary) + '</td>' +
                '<td><span class="aui-lozenge aui-lozenge-subtle">' + escapeHtml(issue.issueType) + '</span></td>' +
                '<td>' + escapeHtml(issue.status) + '</td>' +
                '<td>' + escapeHtml(issue.assignee) + '</td>' +
                '<td style="text-align: center;">' + issue.subtasksCount + '</td>' +
                '<td style="text-align: center;">' + issue.commentsCount + '</td>' +
                '<td style="text-align: center;">' + issue.attachmentsCount + '</td>' +
                '</tr>';
            $tbody.append(row);
        }
    }

    // Enable clone button and update summary
    AJS.$('#clone-btn').prop('disabled', false);
    updateCloneSummary();
}

function updateCloneSummary() {
    if (!currentEpicInfo) return;

    var totalIssues = currentEpicInfo.totalIssues;
    var copyComments = AJS.$('#copy-comments').prop('checked');
    var copyAttachments = AJS.$('#copy-attachments').prop('checked');
    var transition = AJS.$('#transition-to-status').prop('checked');

    var parts = [];
    parts.push('1 Epic + ' + totalIssues + ' issues');

    var options = [];
    if (copyComments) options.push('comments');
    if (copyAttachments) options.push('attachments');
    if (transition) options.push('status transition');

    if (options.length > 0) {
        parts.push('with ' + options.join(', '));
    }

    var targetProject = AJS.$('#target-project').val();
    if (targetProject) {
        parts.push('→ project ' + targetProject);
    }

    AJS.$('#clone-summary').text(parts.join(' '));
}

function pollCloneStatus(taskId) {
    AJS.$.ajax({
        url: REST_URL_CLONE_STATUS + encodeURIComponent(taskId),
        type: 'GET',
        dataType: 'json',
        success: function(response) {
            if (response.status === 'running') {
                // Update progress text
                if (response.total > 0) {
                    AJS.$('#progress-text').html(
                        'Cloning issue ' + response.completed + ' of ' + response.total +
                        (response.currentKey ? ' <strong>(' + escapeHtml(response.currentKey) + ')</strong>' : '') +
                        '<br>Please wait...'
                    );
                }
                // Still running — poll again in 2 seconds
                setTimeout(function() { pollCloneStatus(taskId); }, 2000);
            } else if (response.status === 'paused') {
                // Paused — show pause dialog for user decision
                AJS.dialog2('#progress-modal').hide();
                showPauseDialog(taskId, response.pauseInfo);
            } else {
                // Done
                AJS.dialog2('#progress-modal').hide();
                AJS.$('#clone-btn').prop('disabled', false);
                currentCloneTaskId = null;
                showCloneResult(response.result);
            }
        },
        error: function(xhr, status, error) {
            AJS.dialog2('#progress-modal').hide();
            AJS.$('#clone-btn').prop('disabled', false);
            currentCloneTaskId = null;
            showFlag('<p>Failed to check clone status: ' + error + '</p>', 'error', 'manual');
        }
    });
}

function showPauseDialog(taskId, pauseInfo) {
    var html = '<p>Issue: <strong>' + escapeHtml(pauseInfo.issueKey) + '</strong></p>' +
        '<p>' + escapeHtml(pauseInfo.errorMessage) + '</p>' +
        '<p>The following custom fields could not be copied:</p><ul>';
    for (var i = 0; i < pauseInfo.skippedFields.length; i++) {
        html += '<li>' + escapeHtml(pauseInfo.skippedFields[i]) + '</li>';
    }
    html += '</ul>';

    AJS.$('#pause-dialog-content').html(html);
    currentCloneTaskId = taskId;
    AJS.dialog2('#pause-dialog').show();
}

function sendPauseDecision(taskId, decision) {
    AJS.dialog2('#pause-dialog').hide();

    // Show progress modal again while we wait
    AJS.dialog2('#progress-modal').show();

    AJS.$.ajax({
        url: REST_URL_DECISION + encodeURIComponent(taskId),
        type: 'POST',
        headers: { 'X-Atlassian-Token': 'no-check' },
        contentType: 'application/json; charset=utf-8',
        dataType: 'json',
        data: JSON.stringify({ decision: decision }),
        success: function() {
            // Resume polling
            pollCloneStatus(taskId);
        },
        error: function(xhr, status, error) {
            AJS.dialog2('#progress-modal').hide();
            AJS.$('#clone-btn').prop('disabled', false);
            currentCloneTaskId = null;
            showFlag('<p>Failed to send decision: ' + error + '</p>', 'error', 'manual');
        }
    });
}

function cloneEpic() {
    if (!currentEpicInfo) {
        showFlag('Please load an epic first', 'warning', 'auto');
        return;
    }

    var targetProject = AJS.$('#target-project').val();
    var request = {
        epicKey: currentEpicInfo.epicKey,
        copyComments: AJS.$('#copy-comments').prop('checked'),
        retainCommentDates: AJS.$('#retain-comment-dates').prop('checked'),
        copyAttachments: AJS.$('#copy-attachments').prop('checked'),
        transitionToOriginalStatus: AJS.$('#transition-to-status').prop('checked'),
        addClonePrefix: AJS.$('#add-clone-prefix').prop('checked'),
        summaryFind: AJS.$('#enable-find-replace').prop('checked') ? (AJS.$('#summary-find').val() || '') : '',
        summaryReplace: AJS.$('#enable-find-replace').prop('checked') ? (AJS.$('#summary-replace').val() || '') : '',
        targetProjectKey: targetProject || ''
    };

    // Show progress modal with default text
    AJS.$('#progress-text').html('Please wait while the epic is being cloned.<br>This may take a while for large epics.');
    AJS.dialog2('#progress-modal').show();
    AJS.$('#clone-btn').prop('disabled', true);

    AJS.$.ajax({
        url: REST_URL_CLONE,
        type: 'POST',
        headers: { 'X-Atlassian-Token': 'no-check' },
        contentType: 'application/json; charset=utf-8',
        dataType: 'json',
        data: JSON.stringify(request),
        success: function(response) {
            if (response.taskId) {
                // Async — start polling
                currentCloneTaskId = response.taskId;
                pollCloneStatus(response.taskId);
            } else {
                // Unexpected response
                AJS.dialog2('#progress-modal').hide();
                AJS.$('#clone-btn').prop('disabled', false);
                showFlag('<p>Unexpected response from server</p>', 'error', 'manual');
            }
        },
        error: function(xhr, status, error) {
            AJS.dialog2('#progress-modal').hide();
            AJS.$('#clone-btn').prop('disabled', false);

            var errorMsg = 'Clone failed: ' + error;
            if (xhr.responseText) {
                try {
                    var resp = JSON.parse(xhr.responseText);
                    if (resp.errors && resp.errors.length > 0) {
                        errorMsg = resp.errors.join(', ');
                    } else if (resp.error) {
                        errorMsg = resp.error;
                    }
                } catch(e) {}
            }

            showFlag('<p>' + errorMsg + '</p>', 'error', 'manual');
        }
    });
}

function showCloneResult(result) {
    var $header = AJS.$('#result-modal-header');
    var $successContent = AJS.$('#result-success-content');
    var $errorContent = AJS.$('#result-error-content');

    if (result.success) {
        $header.css('background-color', '#14892c');
        AJS.$('#result-modal-title').text('Clone Successful').css('color', 'white');

        AJS.$('#result-message').text(result.message || 'Epic cloned successfully');
        AJS.$('#result-epic-link')
            .attr('href', AJS.contextPath() + '/browse/' + result.clonedEpicKey)
            .text(result.clonedEpicKey);

        var clonedCount = result.clonedIssueKeys ? result.clonedIssueKeys.length : 0;
        AJS.$('#result-issues-count').text(clonedCount);

        var $issuesList = AJS.$('#result-issues-list');
        $issuesList.empty();

        if (result.clonedIssueKeys && result.clonedIssueKeys.length > 0) {
            for (var i = 0; i < result.clonedIssueKeys.length; i++) {
                var key = result.clonedIssueKeys[i];
                $issuesList.append(
                    '<a href="' + AJS.contextPath() + '/browse/' + key + '" target="_blank" style="display: inline-block; margin: 3px 8px 3px 0;">' +
                    key + '</a>'
                );
            }
        }

        if (result.errors && result.errors.length > 0) {
            $issuesList.append('<div class="aui-message aui-message-warning" style="margin-top: 15px;"><p><strong>Warnings:</strong></p><ul style="margin: 5px 0 0 20px;"></ul></div>');
            var $warnings = $issuesList.find('ul');
            for (var j = 0; j < result.errors.length; j++) {
                $warnings.append('<li>' + escapeHtml(result.errors[j]) + '</li>');
            }
        }

        $successContent.show();
        $errorContent.hide();
    } else {
        $header.css('background-color', '#d04437');
        AJS.$('#result-modal-title').html('<span class="aui-icon aui-icon-small aui-iconfont-error" style="color: white;"></span> Clone Failed').css('color', 'white');

        var $errors = AJS.$('#result-errors');
        $errors.empty();

        if (result.errors && result.errors.length > 0) {
            var $list = AJS.$('<ul style="margin: 10px 0 0 20px;"></ul>');
            for (var k = 0; k < result.errors.length; k++) {
                $list.append('<li>' + escapeHtml(result.errors[k]) + '</li>');
            }
            $errors.append($list);
        } else {
            $errors.text('Unknown error occurred');
        }

        $successContent.hide();
        $errorContent.show();
    }

    AJS.dialog2('#result-modal').show();
}

var projectsList = [];

function loadProjects() {
    AJS.$.ajax({
        url: REST_URL_PROJECTS,
        type: 'GET',
        dataType: 'json',
        success: function(projects) {
            for (var i = 0; i < projects.length; i++) {
                var p = projects[i];
                projectsList.push({ id: p.key, text: p.key + ' - ' + p.name });
            }
        }
    });
}

function initTargetProjectSelect2() {
    AJS.$('#target-project').auiSelect2({
        placeholder: 'Same project (default)',
        allowClear: true,
        query: function(options) {
            var term = (options.term || '').toLowerCase();
            var filtered = [];
            for (var i = 0; i < projectsList.length; i++) {
                if (!term || projectsList[i].text.toLowerCase().indexOf(term) >= 0) {
                    filtered.push(projectsList[i]);
                }
            }
            options.callback({ results: filtered });
        },
        formatResult: function(item) { return escapeHtml(item.text); },
        formatSelection: function(item) { return escapeHtml(item.text); }
    });
}

function loadDefaultSettings() {
    AJS.$.ajax({
        url: REST_URL_SETTINGS,
        type: 'GET',
        dataType: 'json',
        success: function(data) {
            if (data) {
                if (typeof data.copyComments !== 'undefined')
                    AJS.$('#copy-comments').prop('checked', data.copyComments);
                if (typeof data.retainDates !== 'undefined')
                    AJS.$('#retain-comment-dates').prop('checked', data.retainDates);
                if (typeof data.copyAttachments !== 'undefined')
                    AJS.$('#copy-attachments').prop('checked', data.copyAttachments);
                if (typeof data.transitionStatus !== 'undefined')
                    AJS.$('#transition-to-status').prop('checked', data.transitionStatus);
                // Toggle retain-dates visibility based on copy-comments
                AJS.$('#retain-comment-dates').closest('.checkbox').toggle(data.copyComments !== false);
            }
        },
        error: function() {
            // Silently ignore — use HTML defaults
        }
    });
}

AJS.toInit(function() {
    // Load admin-configured defaults
    loadDefaultSettings();

    // Load projects list and init Select2
    loadProjects();
    initTargetProjectSelect2();

    // Initialize Select2 AJAX search on epic key input
    AJS.$('#epic-key-input').auiSelect2({
        placeholder: 'Type epic key or summary...',
        minimumInputLength: 1,
        allowClear: true,
        ajax: {
            url: REST_URL_SEARCH,
            dataType: 'json',
            quietMillis: 300,
            data: function(term) {
                return { query: term };
            },
            results: function(data) {
                return { results: data.results || [] };
            }
        },
        formatResult: function(item) {
            return escapeHtml(item.text);
        },
        formatSelection: function(item) {
            return escapeHtml(item.text);
        }
    });

    // On Select2 change — load epic info
    AJS.$('#epic-key-input').on('change', function(e) {
        if (e.val) {
            loadEpicInfo(e.val);
        } else {
            // Cleared selection — hide info
            AJS.$('#epic-info-section').hide();
            AJS.$('#clone-btn').prop('disabled', true);
            AJS.$('#clone-summary').text('');
            currentEpicInfo = null;
        }
    });

    // Clone button click
    AJS.$(document).on('click', '#clone-btn', function(e) {
        e.preventDefault();
        cloneEpic();
    });

    // Options change - update summary
    AJS.$('#copy-comments, #retain-comment-dates, #copy-attachments, #transition-to-status').on('change', function() {
        updateCloneSummary();
    });

    // Target project change - update summary
    AJS.$(document).on('change', '#target-project', function() {
        updateCloneSummary();
    });

    // Find & Replace checkbox - toggle fields
    AJS.$('#enable-find-replace').on('change', function() {
        var isChecked = AJS.$(this).prop('checked');
        AJS.$('#find-replace-fields').toggle(isChecked);
        if (!isChecked) {
            AJS.$('#summary-find').val('');
            AJS.$('#summary-replace').val('');
        }
    });

    // Copy comments checkbox - toggle retain dates checkbox
    AJS.$('#copy-comments').on('change', function() {
        var isChecked = AJS.$(this).prop('checked');
        AJS.$('#retain-comment-dates').prop('disabled', !isChecked);
        if (!isChecked) {
            AJS.$('#retain-comment-dates').prop('checked', false);
        }
    });

    // Pause dialog — Continue button
    AJS.$(document).on('click', '#pause-continue-btn', function() {
        if (currentCloneTaskId) {
            sendPauseDecision(currentCloneTaskId, 'continue');
        }
    });

    // Pause dialog — Cancel button
    AJS.$(document).on('click', '#pause-cancel-btn', function() {
        if (currentCloneTaskId) {
            sendPauseDecision(currentCloneTaskId, 'cancel');
        }
    });

    // Result modal close
    AJS.$(document).on('click', '#result-close-btn', function() {
        AJS.dialog2('#result-modal').hide();
    });

    // Check for preloaded epic key
    var preloadedKey = AJS.$('#epic-key-input').val();
    if (preloadedKey && preloadedKey.trim()) {
        var key = preloadedKey.trim().toUpperCase();
        AJS.$('#epic-key-input').auiSelect2('data', { id: key, text: key });
        loadEpicInfo(key);
    }
});
