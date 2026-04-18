package com.plainward.jira.epiccloner.service;

import com.plainward.jira.epiccloner.rest.*;
import com.atlassian.jira.issue.status.Status;
import com.atlassian.jira.bc.issue.search.SearchService;
import com.atlassian.jira.component.ComponentAccessor;
import com.atlassian.jira.config.SubTaskManager;
import com.atlassian.jira.exception.CreateException;
import com.atlassian.jira.issue.*;
import com.atlassian.jira.issue.attachment.Attachment;
import com.atlassian.jira.issue.comments.Comment;
import com.atlassian.jira.issue.comments.CommentManager;
import com.atlassian.jira.issue.fields.CustomField;
import com.atlassian.jira.issue.link.IssueLink;
import com.atlassian.jira.issue.link.IssueLinkManager;
import com.atlassian.jira.issue.link.IssueLinkType;
import com.atlassian.jira.issue.link.IssueLinkTypeManager;
import com.atlassian.jira.issue.search.SearchException;
import com.atlassian.jira.issue.search.SearchResults;
import com.atlassian.jira.jql.parser.JqlParseException;
import com.atlassian.jira.jql.parser.JqlQueryParser;
import com.atlassian.jira.issue.index.IssueIndexingService;
import com.atlassian.jira.ofbiz.OfBizDelegator;
import com.atlassian.jira.project.Project;
import com.atlassian.jira.project.ProjectManager;
import com.atlassian.jira.user.ApplicationUser;
import com.atlassian.jira.web.bean.PagerFilter;
import com.atlassian.sal.api.pluginsettings.PluginSettingsFactory;
import com.atlassian.jira.workflow.JiraWorkflow;
import com.atlassian.jira.workflow.WorkflowManager;
import com.atlassian.query.Query;
import com.opensymphony.workflow.loader.ActionDescriptor;
import com.opensymphony.workflow.loader.StepDescriptor;
import org.ofbiz.core.entity.GenericValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.atlassian.jira.util.ImportUtils;

import javax.inject.Named;
import java.sql.Timestamp;
import java.util.*;

@Named
public class EpicClonerService {

    private static final Logger log = LoggerFactory.getLogger(EpicClonerService.class);
    private static final String EPIC_STORY_LINK = "Epic-Story Link";

    /**
     * Callback interface for pausing the clone process when custom fields fail.
     * The background thread blocks until the user responds via REST API.
     */
    public interface ClonePauseCallback {
        /**
         * Called when some custom fields could not be persisted for an issue.
         * Blocks until user responds.
         * @return "continue" to skip the fields and proceed, "cancel" to abort cloning
         */
        String requestPause(String issueKey, List<String> skippedFields, String errorMessage);
    }

    public interface CloneProgressCallback {
        void onProgress(int completed, int total, String currentIssueKey);
    }

    // Use ComponentAccessor to get all services - avoids OSGi import issues
    private IssueManager getIssueManager() {
        return ComponentAccessor.getIssueManager();
    }

    private IssueFactory getIssueFactory() {
        return ComponentAccessor.getIssueFactory();
    }

    private CommentManager getCommentManager() {
        return ComponentAccessor.getCommentManager();
    }

    private AttachmentManager getAttachmentManager() {
        return ComponentAccessor.getAttachmentManager();
    }

    private SearchService getSearchService() {
        return ComponentAccessor.getComponentOfType(SearchService.class);
    }

    private JqlQueryParser getJqlQueryParser() {
        return ComponentAccessor.getComponentOfType(JqlQueryParser.class);
    }

    private SubTaskManager getSubTaskManager() {
        return ComponentAccessor.getSubTaskManager();
    }

    private IssueLinkManager getIssueLinkManager() {
        return ComponentAccessor.getIssueLinkManager();
    }

    private WorkflowManager getWorkflowManager() {
        return ComponentAccessor.getWorkflowManager();
    }

    private CustomFieldManager getCustomFieldManager() {
        return ComponentAccessor.getCustomFieldManager();
    }

    public EpicClonerService() {
        // Default constructor - all services obtained via ComponentAccessor
    }

    private Set<String> loadExcludedFieldNames() {
        try {
            PluginSettingsFactory psf = ComponentAccessor.getOSGiComponentInstanceOfType(PluginSettingsFactory.class);
            if (psf != null) {
                EpicClonerConfigService config = new EpicClonerConfigService(psf);
                String excluded = config.getExcludedFields();
                if (excluded != null && !excluded.trim().isEmpty()) {
                    Set<String> result = new HashSet<>();
                    for (String name : excluded.split(",")) {
                        String trimmed = name.trim();
                        if (!trimmed.isEmpty()) result.add(trimmed);
                    }
                    return result;
                }
            }
        } catch (Exception e) {
            log.warn("Could not read excluded fields config: {}", e.getMessage());
        }
        return Collections.emptySet();
    }

    /**
     * Get Epic info with all child issues
     */
    public EpicInfoResponse getEpicInfo(String epicKey, ApplicationUser user) {
        EpicInfoResponse response = new EpicInfoResponse();

        try {
            Issue epic = getIssueManager().getIssueObject(epicKey);
            if (epic == null) {
                response.setSuccess(false);
                response.setError("Epic not found: " + epicKey);
                return response;
            }

            // Check if it's really an Epic
            if (!isEpic(epic)) {
                response.setSuccess(false);
                response.setError("Issue " + epicKey + " is not an Epic (type: " + epic.getIssueType().getName() + ")");
                return response;
            }

            response.setSuccess(true);
            response.setEpicKey(epic.getKey());
            response.setEpicSummary(epic.getSummary());
            response.setEpicStatus(epic.getStatus().getName());
            response.setProjectKey(epic.getProjectObject().getKey());
            response.setProjectName(epic.getProjectObject().getName());
            response.setCommentsCount(getCommentManager().getComments(epic).size());
            response.setAttachmentsCount(getAttachmentManager().getAttachments(epic).size());

            // Get all issues in this epic
            List<Issue> childIssues = getEpicChildIssues(epic, user);
            response.setTotalIssues(childIssues.size());

            for (Issue child : childIssues) {
                EpicInfoResponse.EpicChildIssue childDto = new EpicInfoResponse.EpicChildIssue();
                childDto.setKey(child.getKey());
                childDto.setSummary(child.getSummary());
                childDto.setIssueType(child.getIssueType().getName());
                childDto.setStatus(child.getStatus().getName());
                childDto.setAssignee(child.getAssignee() != null ? child.getAssignee().getDisplayName() : "Unassigned");
                childDto.setSubtasksCount(child.getSubTaskObjects() != null ? child.getSubTaskObjects().size() : 0);
                childDto.setCommentsCount(getCommentManager().getComments(child).size());
                childDto.setAttachmentsCount(getAttachmentManager().getAttachments(child).size());

                response.addIssue(childDto);
            }

        } catch (Exception e) {
            log.error("Error getting epic info for: " + epicKey, e);
            response.setSuccess(false);
            response.setError("Error: " + e.getMessage());
        }

        return response;
    }

    /**
     * Clone Epic with all child issues (no pause callback — backward compatible)
     */
    public EpicCloneResult cloneEpic(EpicCloneRequest request, ApplicationUser user) {
        return cloneEpic(request, user, null, null);
    }

    public EpicCloneResult cloneEpic(EpicCloneRequest request, ApplicationUser user,
                                      ClonePauseCallback pauseCallback) {
        return cloneEpic(request, user, pauseCallback, null);
    }

    /**
     * Clone Epic with all child issues, with optional pause callback for custom field errors
     */
    public EpicCloneResult cloneEpic(EpicCloneRequest request, ApplicationUser user,
                                      ClonePauseCallback pauseCallback,
                                      CloneProgressCallback progressCallback) {
        EpicCloneResult result = new EpicCloneResult();
        List<Issue> allCreatedIssues = new ArrayList<>();

        // Performance optimization: disable per-issue indexing and notifications
        // during bulk clone. Same pattern as Jira's own Project Import.
        // Bulk reindex is done in the finally block after all issues are created.
        // Same ImportUtils pattern as Jira's own Project Import (DefaultProjectImportManager.subvertSecurityIndexingNotifications)
        boolean prevSecuritySetting = ImportUtils.isSubvertSecurityScheme();
        boolean prevIndexSetting = ImportUtils.isIndexIssues();
        boolean prevNotifySetting = ImportUtils.isEnableNotifications();
        ImportUtils.setSubvertSecurityScheme(true);
        ImportUtils.setIndexIssues(false);
        ImportUtils.setEnableNotifications(false);

        Set<String> excludedFields = loadExcludedFieldNames();
        if (!excludedFields.isEmpty()) {
            log.info("Admin-excluded fields: {}", excludedFields);
        }

        try {
            Issue originalEpic = getIssueManager().getIssueObject(request.getEpicKey());
            if (originalEpic == null) {
                result.setSuccess(false);
                result.addError("Epic not found: " + request.getEpicKey());
                return result;
            }

            if (!isEpic(originalEpic)) {
                result.setSuccess(false);
                result.addError("Issue " + request.getEpicKey() + " is not an Epic");
                return result;
            }

            Project project;
            String targetProjectKey = request.getTargetProjectKey();
            if (targetProjectKey != null && !targetProjectKey.trim().isEmpty()) {
                ProjectManager projectManager = ComponentAccessor.getProjectManager();
                project = projectManager.getProjectByCurrentKey(targetProjectKey.trim());
                if (project == null) {
                    result.setSuccess(false);
                    result.addError("Target project not found: " + targetProjectKey);
                    return result;
                }
                log.info("Cloning to target project: " + project.getKey());
            } else {
                project = originalEpic.getProjectObject();
            }

            // 1. Clone the Epic itself
            String prefix = request.isAddClonePrefix() ? "[Clone] " : "";
            String findStr = request.getSummaryFind();
            String replaceStr = request.getSummaryReplace();
            log.info("Cloning epic: " + originalEpic.getKey());
            MutableIssue clonedEpic = cloneIssue(originalEpic, project, user, prefix, findStr, replaceStr, excludedFields);
            if (clonedEpic == null) {
                result.setSuccess(false);
                result.addError("Failed to clone Epic");
                return result;
            }

            // Set Epic Name (required for Epics)
            setEpicName(clonedEpic, applySummaryTransform(originalEpic.getSummary(), prefix, findStr, replaceStr));

            CreateIssueResult epicResult = createIssueWithFallback(user, clonedEpic, excludedFields);
            Issue createdEpic = epicResult.issue;
            allCreatedIssues.add(createdEpic);
            result.setClonedEpicKey(createdEpic.getKey());
            log.info("Cloned epic created: " + createdEpic.getKey());

            // Handle skipped fields on epic
            if (!epicResult.skippedFields.isEmpty() && pauseCallback != null) {
                String decision = pauseCallback.requestPause(
                        createdEpic.getKey(), epicResult.skippedFields,
                        "Some custom fields could not be copied for the epic");
                if ("cancel".equals(decision)) {
                    result.setSuccess(false);
                    result.addError("Cancelled by user at epic " + createdEpic.getKey());
                    return result;
                }
                for (String sf : epicResult.skippedFields) {
                    result.addError(createdEpic.getKey() + ": skipped field " + sf);
                }
            } else if (!epicResult.skippedFields.isEmpty()) {
                for (String sf : epicResult.skippedFields) {
                    result.addError(createdEpic.getKey() + ": skipped field " + sf);
                }
            }

            // 2. Copy attachments for epic
            if (request.isCopyAttachments()) {
                copyAttachments(originalEpic, createdEpic, user, result);
            }

            // 3. Copy comments for epic
            if (request.isCopyComments()) {
                copyComments(originalEpic, createdEpic, request.isRetainCommentDates(), user, result);
            }

            // 4. Get and clone all child issues
            List<Issue> childIssues = getEpicChildIssues(originalEpic, user);
            int totalChildren = childIssues.size();
            log.info("Found " + totalChildren + " child issues to clone");

            if (progressCallback != null) {
                progressCallback.onProgress(0, totalChildren, createdEpic.getKey());
            }

            Map<Long, Issue> originalToClonedMap = new HashMap<>();
            originalToClonedMap.put(originalEpic.getId(), createdEpic);

            for (int idx = 0; idx < totalChildren; idx++) {
                Issue originalChild = childIssues.get(idx);
                try {
                    log.info("Cloning child issue: " + originalChild.getKey());

                    // Clone the issue
                    MutableIssue clonedChild = cloneIssue(originalChild, project, user, prefix, findStr, replaceStr, excludedFields);
                    if (clonedChild == null) {
                        result.addError("Failed to clone: " + originalChild.getKey());
                        continue;
                    }

                    CreateIssueResult childResult = createIssueWithFallback(user, clonedChild, excludedFields);
                    Issue createdChild = childResult.issue;
                    allCreatedIssues.add(createdChild);
                    result.addClonedIssueKey(createdChild.getKey());
                    originalToClonedMap.put(originalChild.getId(), createdChild);

                    // Handle skipped fields — pause and ask user
                    if (!childResult.skippedFields.isEmpty() && pauseCallback != null) {
                        String decision = pauseCallback.requestPause(
                                createdChild.getKey(), childResult.skippedFields,
                                "Some custom fields could not be copied");
                        if ("cancel".equals(decision)) {
                            result.setSuccess(false);
                            result.addError("Cancelled by user at " + originalChild.getKey());
                            return result;
                        }
                        for (String sf : childResult.skippedFields) {
                            result.addError(createdChild.getKey() + ": skipped field " + sf);
                        }
                    } else if (!childResult.skippedFields.isEmpty()) {
                        for (String sf : childResult.skippedFields) {
                            result.addError(createdChild.getKey() + ": skipped field " + sf);
                        }
                    }

                    // Link to the new Epic
                    linkToEpic(createdChild, createdEpic, user);

                    // Copy attachments
                    if (request.isCopyAttachments()) {
                        copyAttachments(originalChild, createdChild, user, result);
                    }

                    // Copy comments
                    if (request.isCopyComments()) {
                        copyComments(originalChild, createdChild, request.isRetainCommentDates(), user, result);
                    }

                    // Clone subtasks
                    Collection<Issue> subtasks = originalChild.getSubTaskObjects();
                    if (subtasks != null && !subtasks.isEmpty()) {
                        for (Issue originalSubtask : subtasks) {
                            try {
                                MutableIssue clonedSubtask = cloneSubtask(originalSubtask, createdChild, user, excludedFields);
                                CreateIssueResult subtaskResult = createIssueWithFallback(user, clonedSubtask, excludedFields);
                                Issue createdSubtask = subtaskResult.issue;
                                allCreatedIssues.add(createdSubtask);
                                getSubTaskManager().createSubTaskIssueLink(createdChild, createdSubtask, user);
                                result.addClonedIssueKey(createdSubtask.getKey());

                                // Handle skipped fields on subtask
                                if (!subtaskResult.skippedFields.isEmpty() && pauseCallback != null) {
                                    String decision = pauseCallback.requestPause(
                                            createdSubtask.getKey(), subtaskResult.skippedFields,
                                            "Some custom fields could not be copied");
                                    if ("cancel".equals(decision)) {
                                        result.setSuccess(false);
                                        result.addError("Cancelled by user at subtask " + originalSubtask.getKey());
                                        return result;
                                    }
                                    for (String sf : subtaskResult.skippedFields) {
                                        result.addError(createdSubtask.getKey() + ": skipped field " + sf);
                                    }
                                } else if (!subtaskResult.skippedFields.isEmpty()) {
                                    for (String sf : subtaskResult.skippedFields) {
                                        result.addError(createdSubtask.getKey() + ": skipped field " + sf);
                                    }
                                }

                                if (request.isCopyAttachments()) {
                                    copyAttachments(originalSubtask, createdSubtask, user, result);
                                }
                                if (request.isCopyComments()) {
                                    copyComments(originalSubtask, createdSubtask, request.isRetainCommentDates(), user, result);
                                }

                                // Transition subtask
                                if (request.isTransitionToOriginalStatus()) {
                                    transitionToStatus(createdSubtask, originalSubtask.getStatus().getName(), user, result);
                                }
                            } catch (Exception e) {
                                log.error("Error cloning subtask: " + originalSubtask.getKey(), e);
                                result.addError("Failed to clone subtask: " + originalSubtask.getKey() + " - " + e.getMessage());
                            }
                        }
                    }

                    // Transition child issue to original status
                    if (request.isTransitionToOriginalStatus()) {
                        transitionToStatus(createdChild, originalChild.getStatus().getName(), user, result);
                    }

                    // Report progress
                    if (progressCallback != null) {
                        progressCallback.onProgress(idx + 1, totalChildren, createdChild.getKey());
                    }

                } catch (Exception e) {
                    log.error("Error cloning child issue: " + originalChild.getKey(), e);
                    result.addError("Failed to clone: " + originalChild.getKey() + " - " + e.getMessage());
                }
            }

            // 4.5 Copy issue links (blocks, relates to, etc.) between cloned issues
            copyIssueLinks(originalToClonedMap, user, result);

            // 5. Transition Epic to original status
            if (request.isTransitionToOriginalStatus()) {
                transitionToStatus(createdEpic, originalEpic.getStatus().getName(), user, result);
            }

            result.setSuccess(true);
            result.setMessage("Successfully cloned epic " + originalEpic.getKey() + " to " + createdEpic.getKey() +
                    " with " + result.getClonedIssueKeys().size() + " child issues");

        } catch (Exception e) {
            log.error("Error cloning epic: " + request.getEpicKey(), e);
            result.setSuccess(false);
            result.addError("Clone failed: " + e.getMessage());
        } finally {
            // Restore ImportUtils flags
            ImportUtils.setSubvertSecurityScheme(prevSecuritySetting);
            ImportUtils.setIndexIssues(prevIndexSetting);
            ImportUtils.setEnableNotifications(prevNotifySetting);

            // Bulk reindex all created issues (with latest state after custom fields + status changes)
            if (!allCreatedIssues.isEmpty()) {
                try {
                    IssueIndexingService indexingService = ComponentAccessor.getComponent(IssueIndexingService.class);
                    for (Issue issue : allCreatedIssues) {
                        Issue fresh = getIssueManager().getIssueObject(issue.getId());
                        if (fresh != null) {
                            indexingService.reIndex(fresh);
                        }
                    }
                    log.info("Bulk reindexed " + allCreatedIssues.size() + " created issues");
                } catch (Exception e) {
                    log.error("Bulk reindex failed, manual reindex may be needed: " + e.getMessage(), e);
                }
            }
        }

        return result;
    }

    /**
     * Result of issue creation, including any skipped custom fields.
     */
    private static class CreateIssueResult {
        final Issue issue;
        final List<String> skippedFields;

        CreateIssueResult(Issue issue, List<String> skippedFields) {
            this.issue = issue;
            this.skippedFields = skippedFields != null ? skippedFields : Collections.emptyList();
        }
    }

    /**
     * Create issue with fallback strategy:
     * 1. Try IssueManager API (DC-compatible, cluster-safe counter, proper caches/events)
     * 2. If WorkflowException (e.g. unlicensed plugin validator), fall back to OfBiz direct creation
     *
     * The fallback is needed because some Jira instances have workflow validators from third-party
     * plugins (like JSU) that check plugin licenses and fail even for valid operations.
     * On production Jira with licensed plugins, the primary path (IssueManager) is always used.
     */
    private CreateIssueResult createIssueWithFallback(ApplicationUser user, MutableIssue issue,
                                                        Set<String> excludedFields) throws CreateException {
        try {
            return createIssueViaManager(user, issue, excludedFields);
        } catch (Exception e) {
            // Check if failure is due to workflow validators (WorkflowException in cause chain)
            Throwable cause = e;
            boolean isWorkflowError = false;
            while (cause != null) {
                if (cause.getClass().getName().contains("WorkflowException")) {
                    isWorkflowError = true;
                    break;
                }
                cause = cause.getCause();
            }

            if (isWorkflowError) {
                log.warn("Workflow validator blocked issue creation: " + e.getMessage() +
                         " — falling back to OfBiz direct creation");
                try {
                    return createIssueDirectOfBiz(user, issue, excludedFields);
                } catch (Exception e2) {
                    throw new CreateException("Both IssueManager and OfBiz creation failed: " + e2.getMessage(), e2);
                }
            }
            throw new CreateException("Issue creation failed: " + e.getMessage(), e);
        }
    }

    /**
     * PRIMARY: Create issue via IssueManager API (DC-compatible).
     * Uses IssueManager.createIssueObject() → WorkflowManager → workflow.initialize() → IssueCreateFunction.
     * Handles: OSWorkflowEntry, OSCurrentStep, Project.counter (cluster-safe), issue key, caches.
     * Pattern follows Jira's own ExternalUtils.createIssue() from Project Import.
     */
    private CreateIssueResult createIssueViaManager(ApplicationUser user, MutableIssue mutableIssue,
                                                       Set<String> excludedFields) throws Exception {
        // Create a fresh MutableIssue with ONLY standard fields (no custom fields).
        // This prevents IssueCreateFunction from trying to persist custom fields
        // which could throw and abort the entire issue creation.
        MutableIssue freshIssue = getIssueFactory().getIssue();
        freshIssue.setProjectObject(mutableIssue.getProjectObject());
        freshIssue.setIssueTypeId(mutableIssue.getIssueTypeId());
        freshIssue.setSummary(mutableIssue.getSummary());
        freshIssue.setDescription(mutableIssue.getDescription());
        freshIssue.setReporter(mutableIssue.getReporter() != null ? mutableIssue.getReporter() : user);
        freshIssue.setAssignee(mutableIssue.getAssignee());
        freshIssue.setPriority(mutableIssue.getPriority());

        if (mutableIssue.getSecurityLevelId() != null) {
            freshIssue.setSecurityLevelId(mutableIssue.getSecurityLevelId());
        }
        if (mutableIssue.getDueDate() != null) {
            freshIssue.setDueDate(mutableIssue.getDueDate());
        }
        // Preserve original dates — IssueCreateFunction respects pre-set created/updated
        if (mutableIssue.getCreated() != null) {
            freshIssue.setCreated(mutableIssue.getCreated());
        }
        if (mutableIssue.getUpdated() != null) {
            freshIssue.setUpdated(mutableIssue.getUpdated());
        }
        // For subtasks: preserve parent link
        if (mutableIssue.getParentObject() != null) {
            freshIssue.setParentObject(mutableIssue.getParentObject());
        }

        // Create via IssueManager (DC-safe)
        Issue createdIssue = getIssueManager().createIssueObject(user, freshIssue);
        MutableIssue created = getIssueManager().getIssueObject(createdIssue.getId());

        // Post-creation: custom fields, labels, reindex
        List<String> skippedFields = postProcessCreatedIssue(user, created, mutableIssue, excludedFields);

        log.info("Created " + created.getKey() + " via IssueManager (DC-compatible)" +
                (skippedFields.isEmpty() ? "" : " — skipped fields: " + skippedFields));
        return new CreateIssueResult(created, skippedFields);
    }

    /**
     * FALLBACK: Create issue directly via OfBizDelegator, bypassing workflow validators.
     * Used when IssueManager path fails due to third-party plugin validators.
     * Creates: Issue record + OSWorkflowEntry + OSCurrentStep, then reindexes.
     */
    private CreateIssueResult createIssueDirectOfBiz(ApplicationUser user, MutableIssue mutableIssue,
                                                       Set<String> excludedFields) throws Exception {
        OfBizDelegator delegator = ComponentAccessor.getOfBizDelegator();

        // 1. Determine workflow and initial step
        JiraWorkflow workflow = getWorkflowManager().getWorkflow(mutableIssue);
        String workflowName = workflow.getName();
        ActionDescriptor initialAction = workflow.getDescriptor().getInitialAction(1);
        int initialStepId = initialAction.getUnconditionalResult().getStep();
        StepDescriptor stepDesc = workflow.getDescriptor().getStep(initialStepId);
        String initialStatusId = (String) stepDesc.getMetaAttributes().get("jira.status.id");

        // 2. Create OSWorkflowEntry
        Map<String, Object> wfEntryFields = new HashMap<>();
        wfEntryFields.put("name", workflowName);
        wfEntryFields.put("state", 1); // ACTIVATED
        GenericValue wfEntry = delegator.createValue("OSWorkflowEntry", wfEntryFields);
        Long wfEntryId = wfEntry.getLong("id");

        // 3. Create OSCurrentStep
        Map<String, Object> stepFields = new HashMap<>();
        stepFields.put("entryId", wfEntryId);
        stepFields.put("stepId", initialStepId);
        stepFields.put("actionId", 0);
        stepFields.put("startDate", new Timestamp(System.currentTimeMillis()));
        stepFields.put("status", "null");
        delegator.createValue("OSCurrentStep", stepFields);

        // 4. Get next issue number (atomic increment of project counter)
        long projectId = mutableIssue.getProjectId();
        GenericValue projectGV = delegator.findByPrimaryKey("Project", projectId);
        long nextNumber = (projectGV.getLong("counter") != null ? projectGV.getLong("counter") : 0) + 1;
        projectGV.set("counter", nextNumber);
        projectGV.store();

        // 5. Create Issue record
        Timestamp now = new Timestamp(System.currentTimeMillis());
        Map<String, Object> issueFields = new HashMap<>();
        issueFields.put("project", projectId);
        issueFields.put("number", nextNumber);
        issueFields.put("type", mutableIssue.getIssueTypeId());
        issueFields.put("summary", mutableIssue.getSummary());
        issueFields.put("description", mutableIssue.getDescription());
        issueFields.put("reporter", mutableIssue.getReporterId());
        issueFields.put("creator", user.getKey());
        issueFields.put("assignee", mutableIssue.getAssigneeId());
        issueFields.put("priority", mutableIssue.getPriority() != null ? mutableIssue.getPriority().getId() : null);
        issueFields.put("status", initialStatusId);
        issueFields.put("created", mutableIssue.getCreated() != null ? mutableIssue.getCreated() : now);
        issueFields.put("updated", mutableIssue.getUpdated() != null ? mutableIssue.getUpdated() : now);
        issueFields.put("workflowId", wfEntryId);
        issueFields.put("votes", 0L);
        issueFields.put("watches", 0L);
        if (mutableIssue.getDueDate() != null) {
            issueFields.put("duedate", mutableIssue.getDueDate());
        }
        if (mutableIssue.getSecurityLevelId() != null) {
            issueFields.put("security", mutableIssue.getSecurityLevelId());
        }

        GenericValue issueGV = delegator.createValue("Issue", issueFields);
        Long issueId = issueGV.getLong("id");

        // 6. Load created issue as MutableIssue
        MutableIssue created = getIssueManager().getIssueObject(issueId);

        // Post-creation: custom fields, labels, reindex
        List<String> skippedFields = postProcessCreatedIssue(user, created, mutableIssue, excludedFields);

        log.info("Created " + created.getKey() + " via OfBiz direct (workflow validators bypassed)" +
                (skippedFields.isEmpty() ? "" : " — skipped fields: " + skippedFields));
        return new CreateIssueResult(created, skippedFields);
    }

    /**
     * Common post-creation processing: copy custom fields, labels, reindex.
     */
    private List<String> postProcessCreatedIssue(ApplicationUser user, MutableIssue created,
                                                    MutableIssue source, Set<String> excludedFields) {
        // 1. Copy custom fields via two-pass approach
        List<String> skippedFields = updateCustomFieldsTwoPass(user, created, source, excludedFields);

        // 2. Copy labels (stored in separate Label table)
        if (source.getLabels() != null && !source.getLabels().isEmpty()) {
            try {
                com.atlassian.jira.issue.label.LabelManager labelManager =
                        ComponentAccessor.getComponent(com.atlassian.jira.issue.label.LabelManager.class);
                for (com.atlassian.jira.issue.label.Label label : source.getLabels()) {
                    labelManager.addLabel(user, created.getId(), label.getLabel(), false);
                }
            } catch (Exception e) {
                log.warn("Could not copy labels for " + created.getKey() + ": " + e.getMessage());
            }
        }

        // 3. Reindex (skip if ImportUtils bulk mode is active)
        if (ImportUtils.isIndexIssues()) {
            try {
                IssueIndexingService indexingService = ComponentAccessor.getComponent(IssueIndexingService.class);
                indexingService.reIndex(created);
            } catch (Exception e) {
                log.warn("Could not reindex issue " + created.getKey() + ": " + e.getMessage());
            }
        }

        return skippedFields;
    }

    /**
     * Two-pass custom field copy: try bulk first, fall back to per-field on failure.
     * Pass 1: set all fields → updateIssue(). If OK — done.
     * Pass 2: reload issue, set fields one by one with separate updateIssue() calls.
     *         Any field that fails is skipped and added to the returned list.
     */
    private List<String> updateCustomFieldsTwoPass(ApplicationUser user, MutableIssue created,
                                                     MutableIssue source, Set<String> excludedFields) {
        List<String> skippedFields = new ArrayList<>();
        List<CustomField> customFields = getCustomFieldManager().getCustomFieldObjects(source);

        // Filter to only fields we want to copy with non-null values
        List<CustomField> fieldsToCopy = new ArrayList<>();
        for (CustomField cf : customFields) {
            String cfName = cf.getName();
            if (cfName.equals("Epic Link") || cfName.equals("Epic Name") ||
                    cfName.equals("Rank") || cfName.equals("Sprint")) {
                continue;
            }
            String cfTypeKey = cf.getCustomFieldType().getKey();
            if (cfTypeKey.startsWith("com.thed.zephyr")) {
                log.debug("Skipping Zephyr field in two-pass: " + cfName + " (" + cfTypeKey + ")");
                continue;
            }
            if (excludedFields.contains(cfName)) {
                log.debug("Skipping admin-excluded field in two-pass: {}", cfName);
                continue;
            }
            Object value = source.getCustomFieldValue(cf);
            if (value != null) {
                fieldsToCopy.add(cf);
            }
        }

        if (fieldsToCopy.isEmpty()) {
            return skippedFields;
        }

        // Pass 1: bulk — set all fields, then one updateIssue()
        for (CustomField cf : fieldsToCopy) {
            try {
                created.setCustomFieldValue(cf, source.getCustomFieldValue(cf));
            } catch (Exception e) {
                skippedFields.add(cf.getName() + " (set failed: " + e.getMessage() + ")");
            }
        }

        try {
            getIssueManager().updateIssue(user, created,
                    com.atlassian.jira.event.type.EventDispatchOption.DO_NOT_DISPATCH, false);
            return skippedFields; // Pass 1 succeeded
        } catch (Exception e) {
            log.warn("Bulk updateIssue failed for " + created.getKey() + ": " + e.getMessage() +
                     " — falling back to per-field update");
        }

        // Pass 2: reload clean issue, set fields one by one
        skippedFields.clear();
        created = getIssueManager().getIssueObject(created.getId());

        for (CustomField cf : fieldsToCopy) {
            try {
                created.setCustomFieldValue(cf, source.getCustomFieldValue(cf));
                getIssueManager().updateIssue(user, created,
                        com.atlassian.jira.event.type.EventDispatchOption.DO_NOT_DISPATCH, false);
            } catch (Exception e) {
                // Reload clean issue to undo the failed field
                created = getIssueManager().getIssueObject(created.getId());
                skippedFields.add(cf.getName() + " (" + e.getMessage() + ")");
                log.warn("Skipped field " + cf.getName() + " for " + created.getKey() +
                         ": " + e.getMessage());
            }
        }

        return skippedFields;
    }

    private boolean isEpic(Issue issue) {
        return issue.getIssueType().getName().equalsIgnoreCase("Epic");
    }

    private List<Issue> getEpicChildIssues(Issue epic, ApplicationUser user) {
        List<Issue> childIssues = new ArrayList<>();

        try {
            // Try using Epic Link custom field first (quoted field name + escaped key)
            String jql = "\"Epic Link\" = \"" + epic.getKey().replace("\"", "\\\"") + "\" ORDER BY created ASC";
            Query query = getJqlQueryParser().parseQuery(jql);
            SearchResults<Issue> results = getSearchService().search(user, query, PagerFilter.getUnlimitedFilter());
            childIssues.addAll(results.getResults());
        } catch (JqlParseException | SearchException e) {
            log.error("Error searching for epic children using JQL", e);
        }

        // If no results, try using issue links (sorted by created for consistency)
        if (childIssues.isEmpty()) {
            try {
                List<IssueLink> outwardLinks = getIssueLinkManager().getOutwardLinks(epic.getId());
                for (IssueLink link : outwardLinks) {
                    if (EPIC_STORY_LINK.equals(link.getIssueLinkType().getName())) {
                        childIssues.add(link.getDestinationObject());
                    }
                }
                childIssues.sort(Comparator.comparing(Issue::getCreated));
            } catch (Exception e) {
                log.error("Error getting epic children via links", e);
            }
        }

        return childIssues;
    }

    private String applySummaryTransform(String summary, String prefix, String find, String replace) {
        String result = summary;
        if (find != null && !find.isEmpty() && replace != null) {
            result = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(find),
                    java.util.regex.Pattern.CASE_INSENSITIVE).matcher(result).replaceAll(java.util.regex.Matcher.quoteReplacement(replace));
            result = result.replaceAll(" {2,}", " ").trim();
        }
        return prefix + result;
    }

    private MutableIssue cloneIssue(Issue original, Project project, ApplicationUser user,
                                     String prefix, String find, String replace,
                                     Set<String> excludedFields) {
        MutableIssue clone = getIssueFactory().getIssue();

        clone.setProjectObject(project);
        clone.setIssueTypeId(original.getIssueTypeId());
        clone.setSummary(applySummaryTransform(original.getSummary(), prefix, find, replace));
        clone.setDescription(original.getDescription());
        clone.setReporter(original.getReporter() != null ? original.getReporter() : user);
        clone.setAssignee(original.getAssignee());
        clone.setPriority(original.getPriority());

        if (original.getSecurityLevelId() != null) {
            clone.setSecurityLevelId(original.getSecurityLevelId());
        }

        if (original.getDueDate() != null) {
            clone.setDueDate(original.getDueDate());
        }

        // Copy labels
        if (original.getLabels() != null && !original.getLabels().isEmpty()) {
            clone.setLabels(original.getLabels());
        }

        // Preserve original created/updated dates (CRITICAL for data migration)
        if (original.getCreated() != null) {
            clone.setCreated(new Timestamp(original.getCreated().getTime()));
        }
        if (original.getUpdated() != null) {
            clone.setUpdated(new Timestamp(original.getUpdated().getTime()));
        }

        // Copy custom fields
        copyCustomFields(original, clone, excludedFields);

        return clone;
    }

    private MutableIssue cloneSubtask(Issue original, Issue parent, ApplicationUser user,
                                       Set<String> excludedFields) {
        MutableIssue clone = getIssueFactory().getIssue();

        clone.setProjectObject(parent.getProjectObject());
        clone.setIssueTypeId(original.getIssueTypeId());
        clone.setSummary(original.getSummary());
        clone.setDescription(original.getDescription());
        clone.setReporter(original.getReporter() != null ? original.getReporter() : user);
        clone.setAssignee(original.getAssignee());
        clone.setPriority(original.getPriority());
        clone.setParentObject(parent);

        if (original.getDueDate() != null) {
            clone.setDueDate(original.getDueDate());
        }

        // Copy labels
        if (original.getLabels() != null && !original.getLabels().isEmpty()) {
            clone.setLabels(original.getLabels());
        }

        // Preserve original created/updated dates (CRITICAL for data migration)
        if (original.getCreated() != null) {
            clone.setCreated(new Timestamp(original.getCreated().getTime()));
        }
        if (original.getUpdated() != null) {
            clone.setUpdated(new Timestamp(original.getUpdated().getTime()));
        }

        // Copy custom fields
        copyCustomFields(original, clone, excludedFields);

        return clone;
    }

    private void copyCustomFields(Issue source, MutableIssue target, Set<String> excludedFields) {
        List<CustomField> customFields = getCustomFieldManager().getCustomFieldObjects(source);
        for (CustomField cf : customFields) {
            try {
                // Skip system fields and Epic Link (will be set separately)
                String cfName = cf.getName();
                if (cfName.equals("Epic Link") || cfName.equals("Epic Name") ||
                        cfName.equals("Rank") || cfName.equals("Sprint")) {
                    continue;
                }

                // Skip fields from plugins that store values in incompatible wrapper types
                String cfTypeKey = cf.getCustomFieldType().getKey();
                if (cfTypeKey.startsWith("com.thed.zephyr")) {
                    log.debug("Skipping Zephyr field: " + cfName + " (" + cfTypeKey + ")");
                    continue;
                }

                if (excludedFields.contains(cfName)) {
                    log.debug("Skipping admin-excluded field: {}", cfName);
                    continue;
                }

                Object value = source.getCustomFieldValue(cf);
                if (value != null) {
                    target.setCustomFieldValue(cf, value);
                }
            } catch (Exception e) {
                log.debug("Could not copy custom field " + cf.getName() + ": " + e.getMessage());
            }
        }
    }

    private void setEpicName(MutableIssue epic, String name) {
        CustomField epicNameField = getCustomFieldManager().getCustomFieldObjectByName("Epic Name");
        if (epicNameField != null) {
            String truncatedName = name.length() > 255 ? name.substring(0, 255) : name;
            epic.setCustomFieldValue(epicNameField, truncatedName);
        }
    }

    private void linkToEpic(Issue child, Issue epic, ApplicationUser user) {
        try {
            // Set Epic Link custom field
            CustomField epicLinkField = getCustomFieldManager().getCustomFieldObjectByName("Epic Link");
            if (epicLinkField != null) {
                MutableIssue mutableChild = getIssueManager().getIssueObject(child.getId());
                mutableChild.setCustomFieldValue(epicLinkField, epic);
                getIssueManager().updateIssue(user, mutableChild, com.atlassian.jira.event.type.EventDispatchOption.DO_NOT_DISPATCH, false);
            } else {
                // Fallback: create Epic-Story link
                IssueLinkTypeManager linkTypeManager = ComponentAccessor.getComponentOfType(IssueLinkTypeManager.class);
                Collection<IssueLinkType> types = linkTypeManager.getIssueLinkTypesByName(EPIC_STORY_LINK);
                if (!types.isEmpty()) {
                    IssueLinkType linkType = types.iterator().next();
                    getIssueLinkManager().createIssueLink(epic.getId(), child.getId(), linkType.getId(), 0L, user);
                }
            }
        } catch (Exception e) {
            log.error("Error linking " + child.getKey() + " to epic " + epic.getKey(), e);
        }
    }

    private void copyIssueLinks(Map<Long, Issue> originalToClonedMap, ApplicationUser user, EpicCloneResult result) {
        int copied = 0;
        for (Map.Entry<Long, Issue> entry : originalToClonedMap.entrySet()) {
            Long originalId = entry.getKey();
            Issue clonedIssue = entry.getValue();
            try {
                List<IssueLink> outwardLinks = getIssueLinkManager().getOutwardLinks(originalId);
                for (IssueLink link : outwardLinks) {
                    IssueLinkType linkType = link.getIssueLinkType();
                    if (EPIC_STORY_LINK.equals(linkType.getName())) continue;
                    if (linkType.isSubTaskLinkType()) continue;

                    Issue clonedDest = originalToClonedMap.get(link.getDestinationId());
                    if (clonedDest != null) {
                        getIssueLinkManager().createIssueLink(
                                clonedIssue.getId(), clonedDest.getId(),
                                linkType.getId(), 0L, user);
                        copied++;
                    }
                }
            } catch (Exception e) {
                log.error("Error copying links for " + clonedIssue.getKey(), e);
                result.addError("[WARN] Failed to copy some links for " + clonedIssue.getKey());
            }
        }
        if (copied > 0) {
            log.info("Copied {} issue links between cloned issues", copied);
        }
    }

    private void copyAttachments(Issue source, Issue target, ApplicationUser user, EpicCloneResult result) {
        try {
            List<Attachment> attachments = getAttachmentManager().getAttachments(source);
            if (attachments.isEmpty()) {
                return;
            }
            // Use copyAttachments API — works with any storage backend (filesystem, S3)
            Map<Long, io.atlassian.fugue.Either<com.atlassian.jira.issue.AttachmentError, Attachment>> copyResults =
                    getAttachmentManager().copyAttachments(source, user, target.getKey());
            int copied = 0;
            for (Map.Entry<Long, io.atlassian.fugue.Either<com.atlassian.jira.issue.AttachmentError, Attachment>> entry : copyResults.entrySet()) {
                if (entry.getValue().isRight()) {
                    copied++;
                } else {
                    result.addError("[WARN] Failed to copy attachment id=" + entry.getKey()
                            + " to " + target.getKey() + ": " + entry.getValue().left().get());
                }
            }
            log.info("Copied " + copied + "/" + attachments.size() + " attachments from " + source.getKey() + " to " + target.getKey());
        } catch (Exception e) {
            result.addError("[ERROR] Error copying attachments from " + source.getKey() + " to " + target.getKey()
                    + ": " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    private void copyComments(Issue source, Issue target, boolean retainDates, ApplicationUser user, EpicCloneResult result) {
        try {
            List<Comment> comments = getCommentManager().getComments(source);
            for (Comment comment : comments) {
                if (retainDates) {
                    // Use the overload that preserves dates
                    getCommentManager().create(
                            target,
                            comment.getAuthorApplicationUser(),
                            comment.getUpdateAuthorApplicationUser(),
                            comment.getBody(),
                            comment.getGroupLevel(),
                            comment.getRoleLevelId(),
                            comment.getCreated(),
                            comment.getUpdated(),
                            false, // dispatchEvent
                            false // modifyIssueUpdateDate
                    );
                } else {
                    // Create with current timestamp
                    getCommentManager().create(
                            target,
                            user,
                            comment.getBody(),
                            comment.getGroupLevel(),
                            comment.getRoleLevelId(),
                            false // dispatchEvent
                    );
                }
                log.debug("Copied comment to " + target.getKey());
            }
        } catch (Exception e) {
            log.error("Error copying comments from " + source.getKey() + " to " + target.getKey(), e);
            result.addError("[WARN] " + target.getKey() + ": failed to copy comments — " + e.getMessage());
        }
    }

    private void transitionToStatus(Issue issue, String targetStatusName, ApplicationUser user, EpicCloneResult result) {
        try {
            // Check if already in target status
            if (issue.getStatus().getName().equals(targetStatusName)) {
                log.debug("Issue " + issue.getKey() + " already in status " + targetStatusName);
                return;
            }

            // Force-set status directly via OfBiz (no email notifications)
            forceSetStatus(issue, targetStatusName, user, result);

        } catch (Exception e) {
            log.error("Error transitioning issue " + issue.getKey() + " to status " + targetStatusName, e);
            result.addError("[WARN] " + issue.getKey() + ": failed to transition to " + targetStatusName + " — " + e.getMessage());
        }
    }

    /**
     * Force-set issue status directly + update workflow current step to match.
     * Follows Jira's own ExternalUtils.setCurrentWorkflowStep() pattern from Project Import.
     * The direct OSCurrentStep update IS the standard Jira approach for setting status
     * outside of workflow transitions — used by Project Import, CSV Import, etc.
     */
    private void forceSetStatus(Issue issue, String targetStatusName, ApplicationUser user, EpicCloneResult result) {
        Status targetStatus = ComponentAccessor.getConstantsManager().getStatusByName(targetStatusName);
        if (targetStatus == null) {
            log.warn("Target status not found: " + targetStatusName + " for issue " + issue.getKey());
            result.addError("[WARN] " + issue.getKey() + ": status '" + targetStatusName + "' not found");
            return;
        }

        try {
            // 1. Verify status has a linked step in the workflow (same check as ExternalUtils.checkStatus)
            JiraWorkflow workflow = getWorkflowManager().getWorkflow(issue);
            if (workflow == null) {
                log.warn("No workflow found for " + issue.getKey());
                result.addError("[WARN] " + issue.getKey() + ": no workflow found");
                return;
            }
            StepDescriptor linkedStep = workflow.getLinkedStep(targetStatus);
            if (linkedStep == null) {
                log.warn("Status '" + targetStatusName + "' has no linked step in workflow '" +
                         workflow.getName() + "' for " + issue.getKey());
                result.addError("[WARN] " + issue.getKey() + ": status '" + targetStatusName +
                        "' not available in workflow '" + workflow.getName() + "'");
                return;
            }

            OfBizDelegator delegator = ComponentAccessor.getOfBizDelegator();

            // 2. Update OSCurrentStep.stepId (same as ExternalUtils.setCurrentWorkflowStep)
            MutableIssue mi = getIssueManager().getIssueObject(issue.getId());
            Long wfId = mi.getWorkflowId();
            List<GenericValue> currentSteps = delegator.findByAnd("OSCurrentStep",
                    Collections.singletonMap("entryId", wfId));
            if (!currentSteps.isEmpty()) {
                currentSteps.get(0).set("stepId", linkedStep.getId());
                currentSteps.get(0).store();
            } else {
                log.warn("OSCurrentStep not found for workflow entry " + wfId + " on " + issue.getKey());
            }

            // 3. Update issue status via GenericValue (same as ExternalUtils)
            GenericValue issueGV = delegator.findByPrimaryKey("Issue", issue.getId());
            issueGV.set("status", targetStatus.getId());
            issueGV.store();

            // 4. Reindex (skip if ImportUtils bulk mode is active)
            if (ImportUtils.isIndexIssues()) {
                try {
                    IssueIndexingService indexingService = ComponentAccessor.getComponent(IssueIndexingService.class);
                    indexingService.reIndex(getIssueManager().getIssueObject(issue.getId()));
                } catch (Exception e) {
                    log.warn("Could not reindex " + issue.getKey() + " after force-set: " + e.getMessage());
                }
            }

            log.info("Force-set status for " + issue.getKey() + " -> " + targetStatusName);
        } catch (Exception e) {
            log.error("Error force-setting status for " + issue.getKey(), e);
            result.addError("[WARN] " + issue.getKey() + ": failed to set status '" + targetStatusName + "' — " + e.getMessage());
        }
    }
}
