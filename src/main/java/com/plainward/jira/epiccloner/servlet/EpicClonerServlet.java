package com.plainward.jira.epiccloner.servlet;

import com.atlassian.jira.component.ComponentAccessor;
import com.atlassian.jira.security.GlobalPermissionManager;
import com.atlassian.jira.security.JiraAuthenticationContext;
import com.atlassian.jira.security.groups.GroupManager;
import com.atlassian.jira.permission.GlobalPermissionKey;
import com.atlassian.jira.user.ApplicationUser;
import com.atlassian.templaterenderer.TemplateRenderer;
import com.atlassian.webresource.api.assembler.PageBuilderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.inject.Inject;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.HashMap;
import java.util.Map;

public class EpicClonerServlet extends HttpServlet {
    private static final Logger log = LoggerFactory.getLogger(EpicClonerServlet.class);

    private static final String EPIC_CLONER_TEMPLATE = "/vm/epic-cloner.vm";

    private TemplateRenderer templateRenderer;
    private PageBuilderService pageBuilderService;

    @Inject
    public EpicClonerServlet(
            TemplateRenderer templateRenderer,
            PageBuilderService pageBuilderService
    ) {
        this.templateRenderer = templateRenderer;
        this.pageBuilderService = pageBuilderService;
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        // Check if user is authenticated
        JiraAuthenticationContext authContext = ComponentAccessor.getJiraAuthenticationContext();
        ApplicationUser user = authContext.getLoggedInUser();
        if (user == null) {
            redirectToLogin(req, resp);
            return;
        }

        // Check if user is administrator OR in bulk-change-users group
        GlobalPermissionManager permissionManager = ComponentAccessor.getGlobalPermissionManager();
        GroupManager groupManager = ComponentAccessor.getGroupManager();
        boolean isAdmin = permissionManager.hasPermission(GlobalPermissionKey.ADMINISTER, user);
        boolean isInBulkChangeGroup = groupManager.isUserInGroup(user, "bulk-change-users");
        if (!isAdmin && !isInBulkChangeGroup) {
            resp.sendError(HttpServletResponse.SC_FORBIDDEN, "Access denied. Administrator or bulk-change-users group membership required.");
            return;
        }

        pageBuilderService.assembler().resources()
                .requireWebResource("com.plainward.jira.epiccloner.epic-cloner:epic-cloner-resources")
                .requireWebResource("com.atlassian.auiplugin:aui-select2")
                .requireWebResource("com.atlassian.auiplugin:aui-form-validation")
                .requireWebResource("com.atlassian.auiplugin:dialog2");

        Map<String, Object> context = new HashMap<>();
        context.put("currentUser", user);

        // Check if epicKey was passed in URL
        String epicKey = req.getParameter("epicKey");
        if (epicKey != null && !epicKey.trim().isEmpty()) {
            context.put("preloadEpicKey", epicKey.trim());
        }

        resp.setContentType("text/html;charset=utf-8");

        templateRenderer.render(EPIC_CLONER_TEMPLATE, context, resp.getWriter());
    }

    private void redirectToLogin(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String currentUrl = req.getRequestURL().toString();
        if (req.getQueryString() != null) {
            currentUrl += "?" + req.getQueryString();
        }
        String loginUrl = req.getContextPath() + "/login.jsp?os_destination=" + URLEncoder.encode(currentUrl, "UTF-8");
        resp.sendRedirect(loginUrl);
    }
}
