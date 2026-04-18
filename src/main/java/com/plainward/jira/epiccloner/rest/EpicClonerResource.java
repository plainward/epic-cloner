package com.plainward.jira.epiccloner.rest;

import com.plainward.jira.epiccloner.service.EpicClonerService;
import com.atlassian.jira.bc.issue.search.SearchService;
import com.atlassian.jira.component.ComponentAccessor;
import com.atlassian.jira.issue.Issue;
import com.atlassian.jira.issue.search.SearchResults;
import com.atlassian.jira.jql.builder.JqlQueryBuilder;
import com.atlassian.jira.jql.parser.JqlQueryParser;
import com.atlassian.query.order.SortOrder;
import com.atlassian.jira.permission.GlobalPermissionKey;
import com.atlassian.jira.permission.ProjectPermissions;
import com.atlassian.jira.project.Project;
import com.atlassian.jira.project.ProjectManager;
import com.atlassian.jira.security.GlobalPermissionManager;
import com.atlassian.jira.security.JiraAuthenticationContext;
import com.atlassian.jira.security.PermissionManager;
import com.atlassian.jira.security.groups.GroupManager;
import com.atlassian.jira.user.ApplicationUser;
import com.atlassian.jira.util.thread.JiraThreadLocalUtil;
import com.atlassian.jira.web.bean.PagerFilter;
import com.atlassian.query.Query;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.ws.rs.*;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.DisposableBean;

@Path("/clone")
public class EpicClonerResource implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(EpicClonerResource.class);
    private static final String BULK_CHANGE_GROUP = "bulk-change-users";
    private static final long TASK_TTL_MS = 10 * 60 * 1000; // 10 minutes
    private static final ExecutorService cloneExecutor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r);
        t.setDaemon(true);
        t.setName("epic-clone-worker");
        return t;
    });

    private static class ClonePauseInfo {
        String issueKey;
        List<String> skippedFields;
        String errorMessage;

        ClonePauseInfo(String issueKey, List<String> skippedFields, String errorMessage) {
            this.issueKey = issueKey;
            this.skippedFields = skippedFields;
            this.errorMessage = errorMessage;
        }

        public String getIssueKey() { return issueKey; }
        public List<String> getSkippedFields() { return skippedFields; }
        public String getErrorMessage() { return errorMessage; }
    }

    private static class CloneTask {
        final long createdAt = System.currentTimeMillis();
        volatile EpicCloneResult result;       // null = still running
        volatile ClonePauseInfo pauseInfo;     // non-null = paused, waiting for user
        volatile String userDecision;          // "continue" | "cancel"
        volatile int progressCompleted;
        volatile int progressTotal;
        volatile String progressCurrentKey;
    }
    // DC: in-memory task tracking relies on sticky sessions (standard Jira DC requirement).
    // If sticky sessions are not configured, status polling may hit a different node and return "Task not found".
    private static final ConcurrentHashMap<String, CloneTask> cloneTasks = new ConcurrentHashMap<>();

    private final EpicClonerService epicClonerService;

    public EpicClonerResource() {
        this.epicClonerService = new EpicClonerService();
    }

    @Override
    public void destroy() {
        log.info("Shutting down epic-clone-worker thread pool");
        cloneExecutor.shutdownNow();
        try {
            cloneExecutor.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private JiraAuthenticationContext getJiraAuthenticationContext() {
        return ComponentAccessor.getJiraAuthenticationContext();
    }

    private boolean hasAccess(ApplicationUser user) {
        if (user == null) return false;
        GlobalPermissionManager permissionManager = ComponentAccessor.getGlobalPermissionManager();
        GroupManager groupManager = ComponentAccessor.getGroupManager();
        boolean isAdmin = permissionManager.hasPermission(GlobalPermissionKey.ADMINISTER, user);
        boolean isInGroup = groupManager.isUserInGroup(user, BULK_CHANGE_GROUP);
        return isAdmin || isInGroup;
    }

    @GET
    @Path("/epic/{epicKey}")
    @Produces({MediaType.APPLICATION_JSON})
    public Response getEpicInfo(@PathParam("epicKey") String epicKey) {
        ApplicationUser currentUser = getJiraAuthenticationContext().getLoggedInUser();

        if (currentUser == null) {
            return Response.status(Response.Status.UNAUTHORIZED)
                    .entity("Authentication required")
                    .build();
        }

        if (!hasAccess(currentUser)) {
            return Response.status(Response.Status.FORBIDDEN)
                    .entity("Administrator or bulk-change-users group membership required")
                    .build();
        }

        log.info("Getting epic info for: {} by user: {}", epicKey, currentUser.getName());

        EpicInfoResponse response = epicClonerService.getEpicInfo(epicKey, currentUser);
        return Response.ok(response).build();
    }

    @GET
    @Path("/search")
    @Produces({MediaType.APPLICATION_JSON})
    public Response searchEpics(@QueryParam("query") String query) {
        ApplicationUser currentUser = getJiraAuthenticationContext().getLoggedInUser();

        if (currentUser == null) {
            return Response.status(Response.Status.UNAUTHORIZED)
                    .entity("Authentication required")
                    .build();
        }

        if (!hasAccess(currentUser)) {
            return Response.status(Response.Status.FORBIDDEN)
                    .entity("Administrator or bulk-change-users group membership required")
                    .build();
        }

        Map<String, Object> response = new HashMap<>();
        List<Map<String, String>> results = new ArrayList<>();

        if (query == null || query.trim().isEmpty()) {
            response.put("results", results);
            return Response.ok(response).build();
        }

        query = query.trim();

        try {
            // Build JQL safely using JqlQueryBuilder (no string concatenation)
            JqlQueryBuilder builder = JqlQueryBuilder.newBuilder();

            if (query.matches("[A-Za-z]+-\\d+")) {
                // Looks like an issue key
                builder.where().issueType().eq("Epic").and().issue().eq(query);
            } else if (query.matches("\\d+")) {
                // Just a number — search by key or summary
                builder.where().issueType().eq("Epic")
                    .and().sub()
                        .issue().eq(query)
                        .or().summary().like(query)
                    .endsub();
            } else {
                // Text — search in summary
                builder.where().issueType().eq("Epic").and().summary().like(query);
            }
            builder.orderBy().issueKey(SortOrder.DESC);

            SearchService searchService = ComponentAccessor.getComponentOfType(SearchService.class);

            Query jqlQuery = builder.buildQuery();
            SearchResults<Issue> searchResults = searchService.search(currentUser, jqlQuery, new PagerFilter<>(15));

            for (Issue issue : searchResults.getResults()) {
                Map<String, String> item = new HashMap<>();
                item.put("id", issue.getKey());
                item.put("text", issue.getKey() + " - " + issue.getSummary());
                results.add(item);
            }
        } catch (Exception e) {
            log.error("Error searching epics: " + e.getMessage(), e);
        }

        response.put("results", results);
        return Response.ok(response).build();
    }

    @POST
    @Consumes({MediaType.APPLICATION_JSON})
    @Produces({MediaType.APPLICATION_JSON})
    public Response cloneEpic(EpicCloneRequest request) {
        ApplicationUser currentUser = getJiraAuthenticationContext().getLoggedInUser();

        if (currentUser == null) {
            return Response.status(Response.Status.UNAUTHORIZED)
                    .entity("Authentication required")
                    .build();
        }

        if (!hasAccess(currentUser)) {
            return Response.status(Response.Status.FORBIDDEN)
                    .entity("Administrator or bulk-change-users group membership required")
                    .build();
        }

        if (request.getEpicKey() == null || request.getEpicKey().trim().isEmpty()) {
            EpicCloneResult errorResult = new EpicCloneResult();
            errorResult.setSuccess(false);
            errorResult.addError("Epic key is required");
            return Response.ok(errorResult).build();
        }

        // Validate target project if specified
        String targetProjectKey = request.getTargetProjectKey();
        if (targetProjectKey != null && !targetProjectKey.trim().isEmpty()) {
            targetProjectKey = targetProjectKey.trim();
            ProjectManager projectManager = ComponentAccessor.getProjectManager();
            Project targetProject = projectManager.getProjectByCurrentKey(targetProjectKey);
            if (targetProject == null) {
                EpicCloneResult errorResult = new EpicCloneResult();
                errorResult.setSuccess(false);
                errorResult.addError("Target project not found: " + targetProjectKey);
                return Response.ok(errorResult).build();
            }
            PermissionManager permissionManager2 = ComponentAccessor.getPermissionManager();
            if (!permissionManager2.hasPermission(ProjectPermissions.CREATE_ISSUES, targetProject, currentUser)) {
                EpicCloneResult errorResult = new EpicCloneResult();
                errorResult.setSuccess(false);
                errorResult.addError("You do not have permission to create issues in project " + targetProjectKey);
                return Response.ok(errorResult).build();
            }
        }

        final String tpk = targetProjectKey;
        log.info("Cloning epic: " + request.getEpicKey() + " by user: " + currentUser.getName() +
                " with options: comments=" + request.isCopyComments() +
                ", retainDates=" + request.isRetainCommentDates() +
                ", attachments=" + request.isCopyAttachments() +
                ", transition=" + request.isTransitionToOriginalStatus() +
                ", targetProject=" + (tpk != null && !tpk.isEmpty() ? tpk : "same"));

        // Evict stale tasks (older than TTL)
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, CloneTask>> it = cloneTasks.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, CloneTask> entry = it.next();
            if (now - entry.getValue().createdAt > TASK_TTL_MS) {
                it.remove();
                log.info("Evicted stale clone task: {}", entry.getKey());
            }
        }

        // Start clone in background, return taskId immediately
        String taskId = UUID.randomUUID().toString();
        CloneTask task = new CloneTask();
        cloneTasks.put(taskId, task);

        final ApplicationUser user = currentUser;
        JiraThreadLocalUtil threadLocalUtil = ComponentAccessor.getComponentOfType(JiraThreadLocalUtil.class);

        // Pause callback: blocks background thread until user responds via /decision endpoint
        EpicClonerService.ClonePauseCallback pauseCallback = (issueKey, skippedFields, errorMsg) -> {
            task.pauseInfo = new ClonePauseInfo(issueKey, skippedFields, errorMsg);
            task.userDecision = null;
            synchronized (task) {
                while (task.userDecision == null) {
                    try {
                        task.wait(30000); // wake every 30s to check
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return "continue"; // on interrupt, default to continue
                    }
                }
            }
            String decision = task.userDecision;
            task.userDecision = null;
            task.pauseInfo = null;
            return decision;
        };

        // Progress callback: updates volatile fields on CloneTask for status polling
        EpicClonerService.CloneProgressCallback progressCallback = (completed, total, currentKey) -> {
            task.progressCompleted = completed;
            task.progressTotal = total;
            task.progressCurrentKey = currentKey;
        };

        Runnable cloneRunnable = () -> {
            try {
                EpicCloneResult result = epicClonerService.cloneEpic(request, user, pauseCallback, progressCallback);
                task.result = result;
            } catch (Exception e) {
                log.error("Async clone failed for epic " + request.getEpicKey(), e);
                EpicCloneResult errorResult = new EpicCloneResult();
                errorResult.setSuccess(false);
                errorResult.addError("Clone failed: " + e.getMessage());
                task.result = errorResult;
            }
        };
        cloneExecutor.submit(threadLocalUtil.wrap(cloneRunnable));

        Map<String, String> response = new HashMap<>();
        response.put("taskId", taskId);
        return Response.ok(response).build();
    }

    @GET
    @Path("/status/{taskId}")
    @Produces({MediaType.APPLICATION_JSON})
    public Response getCloneStatus(@PathParam("taskId") String taskId) {
        ApplicationUser currentUser = getJiraAuthenticationContext().getLoggedInUser();

        if (currentUser == null) {
            return Response.status(Response.Status.UNAUTHORIZED)
                    .entity("Authentication required")
                    .build();
        }

        CloneTask task = cloneTasks.get(taskId);
        if (task == null) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity("Task not found")
                    .build();
        }

        // Check if paused (waiting for user decision)
        if (task.pauseInfo != null && task.userDecision == null) {
            Map<String, Object> paused = new HashMap<>();
            paused.put("status", "paused");
            paused.put("pauseInfo", task.pauseInfo);
            return Response.ok(paused).build();
        }

        if (task.result == null) {
            // Still running — include progress info
            Map<String, Object> running = new HashMap<>();
            running.put("status", "running");
            running.put("completed", task.progressCompleted);
            running.put("total", task.progressTotal);
            running.put("currentKey", task.progressCurrentKey);
            return Response.ok(running).build();
        }

        // Done — remove from map and return result
        cloneTasks.remove(taskId);
        Map<String, Object> response = new HashMap<>();
        response.put("status", "done");
        response.put("result", task.result);
        return Response.ok(response).build();
    }

    @POST
    @Path("/decision/{taskId}")
    @Consumes({MediaType.APPLICATION_JSON})
    @Produces({MediaType.APPLICATION_JSON})
    public Response submitDecision(@PathParam("taskId") String taskId, Map<String, String> body) {
        ApplicationUser currentUser = getJiraAuthenticationContext().getLoggedInUser();

        if (currentUser == null) {
            return Response.status(Response.Status.UNAUTHORIZED)
                    .entity("Authentication required")
                    .build();
        }

        CloneTask task = cloneTasks.get(taskId);
        if (task == null) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity("Task not found")
                    .build();
        }

        String decision = body != null ? body.get("decision") : null;
        if (decision == null || (!decision.equals("continue") && !decision.equals("cancel"))) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity("Invalid decision. Expected 'continue' or 'cancel'.")
                    .build();
        }

        log.info("User " + currentUser.getName() + " decision for task " + taskId + ": " + decision);
        task.userDecision = decision;
        synchronized (task) {
            task.notifyAll();
        }

        Map<String, String> response = new HashMap<>();
        response.put("status", "accepted");
        response.put("decision", decision);
        return Response.ok(response).build();
    }
}
